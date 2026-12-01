# Order Triage

Локальний агент для тікетів про доставку. Оператор отримує категорію, причину й наступну дію за перевіреними даними замовлення.

```mermaid
flowchart LR
    Client["Тікет / оператор"] <-->|"POST /webhook/order-triage"| N8n["n8n"]
    N8n <-->|"POST /triage"| API["triage-api · Spring Boot"]
    API <-->|"Spring AI"| Ollama["Ollama · qwen3:4b"]
    API <-->|"get_order / get_shipment"| MCP["order-mcp-server · тестові дані"]
```

n8n приймає тікет і повертає HTTP-відповідь з `X-Trace-Id`. Модель пропонує MCP-виклики й категорію. Java перевіряє аргументи викликів, схему рішення і відповідність даним доставки. Якщо номер відсутній або неоднозначний, Java одразу просить його уточнити.

## Локальний запуск

Потрібні Docker Desktop або Docker Engine із Compose v2, Ollama на хості та `curl`. Перший запуск завантажує Docker-образи, залежності Maven і модель. [Встановлення Ollama](https://ollama.com/download)

1. Запусти застосунок Ollama або відкрий окремий термінал із `ollama serve`. Потім завантаж модель.

   ```sh
   ollama pull qwen3:4b
   ```

2. У чистому checkout скопіюй приклад конфігурації.

   ```sh
   cp .env.example .env
   ```

   Для Docker Desktop типовий URL Ollama — `http://host.docker.internal:11434`. На Linux із Docker Engine цей хост вказує на шлюз Docker. Дізнайся його через `docker network inspect bridge --format '{{(index .IPAM.Config 0).Gateway}}'`, налаштуй `OLLAMA_HOST=<IP-шлюзу>:11434` у середовищі процесу Ollama й перезапусти Ollama. Якщо Ollama працює за іншою адресою, встанови `OLLAMA_BASE_URL` у `.env`. Для зміни моделі завантаж потрібний тег через `ollama pull` і встанови `OLLAMA_MODEL`. [Мережа Docker Compose](https://docs.docker.com/compose/how-tos/networking/) · [Налаштування Ollama](https://docs.ollama.com/faq)

   Якщо порт `5678` уже зайнятий, встанови `N8N_PORT=5679` у `.env`. Compose публікує тільки n8n на `127.0.0.1`. Локальний HTTP використовує `N8N_SECURE_COOKIE=false`, щоб редактор відкривався в Safari.

3. Збери й запусти три сервіси.

   ```sh
   docker compose up --build --wait --wait-timeout 120
   docker compose ps
   docker compose port n8n 5678
   ```

   Compose вмикає Spring-профіль `demo`. Він фіксує час на `2026-11-30T10:00:00Z` у зоні `Europe/Kyiv`, як у наборі оцінювання.

4. Відкрий адресу n8n, яку показала попередня команда, у браузері з префіксом `http://`. За замовчуванням це [127.0.0.1:5678](http://127.0.0.1:5678/). Створи локальний обліковий запис під час першого запуску. Відкрий новий workflow, у меню `…` вибери **Import from File**, завантаж [n8n/order-triage.json](n8n/order-triage.json) і натисни **Publish**. URL вузла **HTTP Request** уже вказує на `http://triage-api:8080/triage`. [Імпорт workflow у n8n](https://docs.n8n.io/build/manage-workflows/export-and-import.md)

## Два демо через webhook

Запусти з кореня репозиторію після публікації workflow. Перший запит перевіряє також доступ контейнера `triage-api` до Ollama на хості.

```sh
TRIAGE_WEBHOOK_URL="http://$(docker compose port n8n 5678)/webhook/order-triage"

curl -sS -i -H 'Content-Type: application/json' \
  --data '{"ticketId":"DEMO-1042","message":"Посилка не приїхала, замовлення #1042"}' \
  "$TRIAGE_WEBHOOK_URL"

curl -sS -i -H 'Content-Type: application/json' \
  --data '{"ticketId":"DEMO-NO-ID","message":"Посилка не приїхала"}' \
  "$TRIAGE_WEBHOOK_URL"
```

Обидва запити повертають HTTP `200`. Для кожного заголовок `X-Trace-Id` збігається з полем `traceId`. Нижче наведені відповіді з перевірки в чистому каталозі. Під час повторного запуску UUID будуть іншими.

**Прострочена доставка**

```json
{
  "ticketId": "DEMO-1042",
  "orderId": "1042",
  "category": "DELIVERY_DELAYED",
  "reason": "Обіцяна дата доставки 29.11.2026 минула, а відправлення ще в дорозі.",
  "nextAction": "CONTACT_CARRIER",
  "traceId": "0193ac9d-9b2e-4592-ad3d-c8891c221914"
}
```

**Тікет без номера замовлення**

```json
{
  "ticketId": "DEMO-NO-ID",
  "orderId": null,
  "category": "MISSING_ORDER_ID",
  "reason": "У повідомленні немає номера замовлення.",
  "nextAction": "REQUEST_ORDER_ID",
  "traceId": "6936d022-a2e1-4288-8018-51ea268eb9ef"
}
```

Підстав `traceId` із відповіді у команду пошуку.

```sh
docker compose logs --no-log-prefix triage-api | grep -F '"traceId":"ВСТАВ_UUID"'
```

Ключові поля журналу для простроченої доставки.

```jsonl
{"event":"mcp_tool_call","traceId":"0193ac9d-9b2e-4592-ad3d-c8891c221914","tool":"get_order","result":"SUCCESS"}
{"event":"mcp_tool_call","traceId":"0193ac9d-9b2e-4592-ad3d-c8891c221914","tool":"get_shipment","result":"SUCCESS"}
{"event":"triage_completed","traceId":"0193ac9d-9b2e-4592-ad3d-c8891c221914","status":200,"category":"DELIVERY_DELAYED","toolCalls":2}
```

Ключові поля журналу для тікета без номера.

```jsonl
{"event":"triage_completed","traceId":"6936d022-a2e1-4288-8018-51ea268eb9ef","status":200,"category":"MISSING_ORDER_ID","toolCalls":0}
```

## Тести й зупинка

Для тестів потрібен JDK 25. Maven Wrapper збирає обидва модулі й запускає тести без Ollama або Docker.

```sh
./mvnw verify
```

Для окремого прогону 18 тікетів зі справжньою моделлю потрібен Python 3. [Інструкція з оцінювання](docs/triage/README.md#перевірка-якості) · [Контракт REST API та сценарії](docs/triage/README.md)

Щоб зупинити Docker-стек, виконай команду.

```sh
docker compose down
```

Обліковий запис і workflow залишаються в Docker-томі n8n, а Ollama продовжує працювати на хості.
