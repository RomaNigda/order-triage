package org.example.ordertriage.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import org.example.ordertriage.model.DeliveryEvidence;
import org.example.ordertriage.model.TriageCategory;
import org.springframework.stereotype.Component;

@Component
class DeliveryRules {

    private static final DateTimeFormatter DELIVERY_DATE = DateTimeFormatter.ofPattern("dd.MM.uuuu");
    private static final Decision REVIEW = new Decision(
            TriageCategory.REVIEW_REQUIRED, "Підтверджених даних недостатньо для автоматичного рішення.");

    private final Clock clock;

    DeliveryRules(Clock clock) {
        this.clock = clock;
    }

    Decision evaluate(DeliveryEvidence evidence) {
        return evaluate(evidence, today());
    }

    LocalDate today() {
        return LocalDate.now(clock);
    }

    Decision evaluate(DeliveryEvidence evidence, LocalDate today) {
        return switch (evidence) {
            case DeliveryEvidence.Order order -> switch (order) {
                case UNVERIFIED -> REVIEW;
                case NOT_FOUND -> new Decision(
                        TriageCategory.ORDER_NOT_FOUND,
                        "Замовлення не знайдено.");
                case WITHOUT_SHIPMENT -> new Decision(
                        TriageCategory.NO_SHIPMENT,
                        "Для цього замовлення відправлення ще не створено.");
            };
            case DeliveryEvidence.Shipment shipment -> evaluateShipment(shipment, today);
        };
    }

    private Decision evaluateShipment(DeliveryEvidence.Shipment shipment, LocalDate today) {
        LocalDate promisedDate = shipment.promisedDeliveryDate();
        if (!"IN_TRANSIT".equals(shipment.status()) || promisedDate == null) {
            return REVIEW;
        }

        String displayedDate = promisedDate.format(DELIVERY_DATE);
        if (today.isAfter(promisedDate)) {
            return new Decision(TriageCategory.DELIVERY_DELAYED,
                    "Обіцяна дата доставки %s минула, а відправлення ще в дорозі.".formatted(displayedDate));
        }

        return new Decision(TriageCategory.IN_TRANSIT,
                "Відправлення ще в дорозі. Очікувана дата доставки %s.".formatted(displayedDate));
    }

    record Decision(TriageCategory category, String reason) {
    }
}
