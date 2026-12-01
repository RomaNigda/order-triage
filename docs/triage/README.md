# Контракт POST /triage

Тіло запиту та відповіді передаються як `application/json`. Запит містить ідентифікатор тікета й оригінальний текст повідомлення.

| Поле | Правило |
|---|---|
| `ticketId` | Рядок від 1 до 64 символів. Починається з латинської літери або цифри. Далі також дозволені `.`, `_`, `:` та `-`. |
| `message` | Рядок від 1 до 2000 символів Unicode, що містить хоча б один непробільний символ. Довжина враховує пробіли. |

Обидва поля обов’язкові. Некоректний JSON, зайві поля та значення, що порушують [схему запиту](request.schema.json), дають `400`.

## Як визначити номер замовлення

- Шукаємо окремий номер у формі `#1042`, «замовлення 1042» або «замовлення #1042». Слово «замовлення» розпізнаємо в будь-якому регістрі. Номер містить від 1 до 12 ASCII-цифр. Пробіли або табуляція можуть розділяти слово й номер.
- Цифри без одного з цих маркерів пропускаємо. Послідовність цифр має закінчуватися перед кінцем рядка, пробілом або розділовим знаком. Номер зберігаємо рядком із початковими нулями.
- Повтори того самого номера зводимо до одного. Якщо номера немає, повертаємо `MISSING_ORDER_ID`. Якщо є кілька різних номерів, повертаємо `AMBIGUOUS_ORDER_ID`. В обох випадках `orderId` дорівнює `null`, а Ollama й MCP не викликаються.

## Як визначити результат тріажу

Після однозначного номера агент може знайти замовлення за допомогою `get_order(orderId)`. Відсутній запис дає `ORDER_NOT_FOUND`. Запис із `shipmentId: null` дає `NO_SHIPMENT`. Для замовлення з відправленням агент використовує `get_shipment(shipmentId)` з ідентифікатором із відповіді `get_order`.

Для статусу відправлення `IN_TRANSIT` порівнюємо обіцяну дату з поточною календарною датою в зоні `Europe/Kyiv`. До кінця обіцяної дати результат залишається `IN_TRANSIT`, а з початку наступного дня переходить у `DELIVERY_DELAYED`.

Для [тестових сценаріїв](scenarios.json) використовуємо такий Java `Clock`.

```java
Clock clock = Clock.fixed(
        Instant.parse("2026-11-30T10:00:00Z"),
        ZoneId.of("Europe/Kyiv"));
boolean overdue = LocalDate.now(clock).isAfter(promisedDeliveryDate);
```

Якщо отримані дані суперечать висновку моделі або їх бракує для автоматичного рішення, повертаємо `REVIEW_REQUIRED`. У `reason` оператор бачить коротке пояснення українською, засноване на підтверджених даних.

## HTTP-відповіді

| Статус | Коли повертаємо | Тіло |
|---|---|---|
| `200` | Тікет опрацьовано, зокрема якщо треба уточнити номер або провести ручну перевірку. | [Результат тріажу](response.schema.json) |
| `400` | Запит порушує контракт. | [Помилка](error.schema.json) з кодом `INVALID_REQUEST` |
| `503` | Ollama або MCP недоступні чи перевищили таймаут. | [Помилка](error.schema.json) з кодом `DEPENDENCY_UNAVAILABLE` |

`ticketId` у результаті збігається з ідентифікатором у запиті. `traceId` генерується для кожного запиту та повертається також у разі помилки. Кожній категорії відповідає одна дія оператора, яку фіксує схема результату.

У `scenarios.json` поле `dataFile` посилається на [замовлення й відправлення MCP-сервера](../../order-mcp-server/src/main/resources/order-fixtures.json). Поля `request` та `expected.body` містять приклади JSON, `expected.toolCalls` задає порядок спроб MCP-викликів, а `setup` описує підставну відповідь або збій для тесту. У прикладах `traceId` має фіксоване значення для читабельності. У тесті API перевіряємо формат фактичного `traceId` і відповідність записам у логах.

## Локальний запуск MCP

З кореня репозиторію зберіть обидва модулі й запустіть тести. Інтеграційний тест MCP використовує випадковий локальний порт і перевіряє список інструментів та ланцюжок `get_order` → `get_shipment`.

```sh
./mvnw verify
```

Запустіть сервер даних у першому терміналі. Він слухає `127.0.0.1:8081` і публікує `/mcp` через Streamable HTTP із протоколом MCP `2026-07-28`.

```sh
java -jar order-mcp-server/target/order-mcp-server-0.0.1-SNAPSHOT.jar
```

## Локальний запуск тріажу з Ollama

Залиште MCP-сервер запущеним. Якщо локальний сервіс Ollama ще не працює, запустіть його в окремому терміналі.

```sh
ollama serve
```

Завантажте модель, яку використовує демо.

```sh
ollama pull qwen3:4b
```

Запустіть REST API в окремому терміналі. Типові адреси залежностей — `http://127.0.0.1:11434` для Ollama та `http://127.0.0.1:8081/mcp` для MCP.

```sh
java -jar triage-api/target/triage-api-0.0.1-SNAPSHOT.jar
```

Надішліть тікет із номером. Після обіцяної дати 29.11.2026 відповідь для `#1042` містить `DELIVERY_DELAYED` і `CONTACT_CARRIER`.

```sh
curl -sS -H 'Content-Type: application/json' \
  --data '{"ticketId":"DEMO-1042","message":"Посилка не приїхала, замовлення #1042"}' \
  http://127.0.0.1:8080/triage
```

Надішліть тікет без номера. API поверне `MISSING_ORDER_ID` і `REQUEST_ORDER_ID` без звернень до Ollama або MCP.

```sh
curl -sS -H 'Content-Type: application/json' \
  --data '{"ticketId":"DEMO-NO-ID","message":"Посилка не приїхала"}' \
  http://127.0.0.1:8080/triage
```

Для тікета з однозначним номером API отримує описи інструментів через `tools/list`. Модель пропонує до двох MCP-викликів. Java перевіряє назви й аргументи, виконує допустимі запити і просить модель класифікувати підтверджені дані, включно з ознакою прострочення, обчисленою з обіцяної дати. На весь тріаж є до трьох звернень до Ollama та 45 секунд. Для налаштування використовуйте `triage.agent.timeout`, `triage.mcp.endpoint`, `triage.mcp.timeout` і `spring.ai.ollama.base-url`.

Java перевіряє остаточні `category` та `nextAction` за [схемою рішення моделі](../../triage-api/src/main/resources/model-decision.schema.json) і зіставляє їх із правилами доставки. Невалідний або суперечливий висновок дає `200 REVIEW_REQUIRED`. Якщо зупинити MCP і повторити запит із номером, API поверне `503 DEPENDENCY_UNAVAILABLE`.

## Перевірка якості

`./mvnw verify` перевіряє обидва Java-модулі без запуску Ollama. HTTP-тести підставляють відповіді моделі та MCP, а окремий інтеграційний тест перевіряє MCP-сервер через локальний порт. GitHub Actions запускає цю перевірку на JDK 25 для pull request і кожного push до `main`. [Конфігурація CI](../../.github/workflows/ci.yml)

Для оцінювання зі справжньою моделлю зберіть JAR, запустіть MCP-сервер та Ollama з моделлю `qwen3:4b` за інструкцією вище. Запустіть окремий екземпляр API на порту 8082 з фіксованою датою із файлу сценаріїв. Це дає змогу повторити випадок, коли обіцяна дата доставки збігається з поточною.

```sh
TRIAGE_EVAL_CLOCK=$(python3 -c 'import json; print(json.load(open("docs/triage/scenarios.json"))["clock"]["instant"])')
java -jar triage-api/target/triage-api-0.0.1-SNAPSHOT.jar \
  --server.port=8082 --server.address=127.0.0.1 \
  --triage.clock.fixed-instant="$TRIAGE_EVAL_CLOCK" \
  | tee /tmp/order-triage-evaluation.log
```

З кореня репозиторію в іншому терміналі запустіть оцінювання. Скрипту досить стандартної бібліотеки Python 3. Якщо зміните модель в API, передайте той самий тег у `--model` для звіту.

```sh
python3 evaluation/run.py --api-url http://127.0.0.1:8082/triage \
  --log-file /tmp/order-triage-evaluation.log --model qwen3:4b \
  --report /tmp/order-triage-evaluation.json
```

Скрипт звіряє HTTP-відповідь, категорію, дію та порядок MCP-викликів. Він знаходить записи в журналі за `X-Trace-Id`, показує час кожного запиту і повертає ненульовий код, якщо є невідповідності. [18 синтетичних тікетів](../../evaluation/tickets.json)

### Оцінювання через webhook у Docker Compose

Запустіть стек і опублікуйте workflow за [інструкцією локального запуску](../../README.md#локальний-запуск). У першому терміналі збережіть нові записи журналу.

```sh
docker compose logs --follow --no-log-prefix --tail 0 triage-api > /tmp/order-triage-webhook.log
```

В окремому терміналі виконайте прогін через опублікований webhook.

```sh
python3 evaluation/run.py \
  --api-url "http://$(docker compose port n8n 5678)/webhook/order-triage" \
  --log-file /tmp/order-triage-webhook.log --model qwen3:4b \
  --report /tmp/order-triage-webhook-report.json
```

Зупиніть читання журналу клавішами Ctrl+C після завершення прогону.

У релізі `v1.0.0` усі 18 тікетів пройшли через опублікований webhook із моделлю `qwen3:4b`. Запити з номером `#01042` та проханням про трек-номер замовлення `1044` повернули `ORDER_NOT_FOUND` і `NO_SHIPMENT` відповідно. [Звіт v1.0.0](../../evaluation/v1.0.0.json)

### Перший прогін

Перший повний прогін від 1 грудня 2026 року з `qwen3:4b` (digest `359d7dd4bcda`) пройшов 16 із 18 тікетів, зокрема обидва демо. Для 10 тікетів, які проходять через модель, збіглися 8 результатів, а медіана часу запиту становила 14,7 с. Решта 8 тікетів пройшли з медіаною 2,5 мс. [Повний JSON-звіт](../../evaluation/baseline.json)

У двох випадках API повернув `REVIEW_REQUIRED` без MCP-викликів: для замовлення `#01042` з початковим нулем та для прохання надати трек-номер замовлення `1044`. Звіт містить очікувану дію і фактичний результат для кожного з цих тікетів.

## Ручне налаштування n8n

Готовий [workflow Order Triage](../../n8n/order-triage.json) можна завантажити через **Import from File** і опублікувати через **Publish**. Він використовує адресу `http://triage-api:8080/triage` в мережі Docker Compose. Якщо запускаєш n8n окремо, зміни URL у вузлі **HTTP Request** за таблицею нижче.

Запусти MCP-сервер і Ollama за інструкціями вище. Запусти `triage-api` з виведенням журналу в термінал і файл.

```sh
java -jar triage-api/target/triage-api-0.0.1-SNAPSHOT.jar | tee /tmp/order-triage-api.log
```

### 1. Збери workflow

Створи **Order Triage** і з’єднай вузли **Webhook → HTTP Request → Respond to Webhook**.

| Вузол | Поле | Значення |
|---|---|---|
| Webhook | HTTP Method | `POST` |
| Webhook | Path | `order-triage` |
| Webhook | Respond | **Using 'Respond to Webhook' Node** |
| HTTP Request | Method | `POST` |
| HTTP Request | URL | `http://127.0.0.1:8080/triage`, якщо n8n запущено на тому самому комп’ютері. Для Docker Desktop використай `http://host.docker.internal:8080/triage`. |
| HTTP Request | Send Body → Body Content Type → Specify Body | Увімкни **Send Body**, вибери **JSON → Using JSON** і встанови вираз `{{ $json.body }}`. |
| HTTP Request | Options → Response | Увімкни **Include Response Headers and Status** та **Never Error**. Вибери **Response Format → JSON**. |
| HTTP Request | Options → Timeout | `50000` мс. |
| Respond to Webhook | Respond With → Response Body | **JSON**, вираз `{{ $json.body }}`. |
| Respond to Webhook | Options → Response Code | Вираз `{{ $json.statusCode }}`. |
| Respond to Webhook | Options → Response Headers | Ім’я `X-Trace-Id`, значення у режимі Expression `{{ $json.body.traceId }}`. |

Для значень у подвійних фігурних дужках перемкни відповідне поле в **Expression**. **Never Error** дозволяє передати відповіді Java з HTTP-статусами `400` і `503` у вузол **Respond to Webhook**. [Webhook](https://docs.n8n.io/integrations/builtin/core-nodes/n8n-nodes-base.webhook/) · [HTTP Request](https://docs.n8n.io/integrations/builtin/core-nodes/n8n-nodes-base.httprequest/) · [Respond to Webhook](https://docs.n8n.io/integrations/builtin/core-nodes/n8n-nodes-base.respondtowebhook/)

### 2. Перевір через webhook

У вузлі **Webhook** натисни **Listen for Test Event** і надішли один запит на **Test URL**, наприклад `http://127.0.0.1:5678/webhook-test/order-triage`. Після цього опублікуй workflow через **Publish** і використовуй **Production URL** у наступних запитах.

```sh
triage_webhook_url='http://127.0.0.1:5678/webhook/order-triage'

curl -sS -i -H 'Content-Type: application/json' \
  --data '{"ticketId":"N8N-1042","message":"Посилка не приїхала, замовлення #1042"}' \
  "$triage_webhook_url"

curl -sS -i -H 'Content-Type: application/json' \
  --data '{"ticketId":"N8N-NO-ID","message":"Посилка не приїхала"}' \
  "$triage_webhook_url"

curl -sS -i -H 'Content-Type: application/json' \
  --data '{"ticketId":"N8N-BAD","message":""}' \
  "$triage_webhook_url"
```

Очікувані відповіді по черзі — `200 DELIVERY_DELAYED`, `200 MISSING_ORDER_ID` і `400 INVALID_REQUEST`. Для перевірки збою залиш n8n і `triage-api` запущеними, зупини MCP-сервер та повтори перший запит. Очікувана відповідь — `503 DEPENDENCY_UNAVAILABLE`. Після перевірки запусти MCP-сервер знову.

Скопіюй `traceId` із тіла кожної відповіді й звір його із заголовком `X-Trace-Id`. Встав UUID в команду пошуку в журналі Java.

```sh
rg --fixed-strings '"traceId":"ВСТАВ_UUID"' /tmp/order-triage-api.log
```

Для `#1042` очікуй два записи `mcp_tool_call` з `get_order`, `get_shipment` та `result: SUCCESS`, а також один `triage_completed` із `toolCalls: 2`. Для тікета без номера буде підсумковий запис із `toolCalls: 0`.

### 3. Експортуй і перевір імпорт

У меню workflow вибери **Download** і збережи файл у репозиторії як `n8n/order-triage.json`. У чистому інстансі n8n вибери **Import from File**, завантаж цей JSON, перевір URL вузла **HTTP Request**, опублікуй workflow й повтори два основні запити. [Експорт та імпорт в n8n](https://docs.n8n.io/build/manage-workflows/export-and-import.md)
