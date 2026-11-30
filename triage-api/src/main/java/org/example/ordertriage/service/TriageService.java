package org.example.ordertriage.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.example.ordertriage.dto.TriageRequest;
import org.example.ordertriage.dto.TriageResponse;
import org.example.ordertriage.model.DeliveryEvidence;
import org.example.ordertriage.model.TriageCategory;
import org.springframework.stereotype.Service;

@Service
public class TriageService {

    private static final Pattern ORDER_ID = Pattern.compile(
            "(?<![\\p{L}\\p{M}\\p{N}_#])(?:замовлення[ \\t]+#?|#)"
                    + "([0-9]{1,12})(?=\\z|[\\s\\p{P}&&[^_]])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);

    private final DeliveryRules rules;
    private final Optional<DeliveryLookup> deliveryLookup;

    TriageService(DeliveryRules rules, Optional<DeliveryLookup> deliveryLookup) {
        this.rules = rules;
        this.deliveryLookup = deliveryLookup;
    }

    public TriageResponse triage(TriageRequest request) {
        List<String> orderIds = ORDER_ID.matcher(request.message()).results()
                .map(match -> match.group(1))
                .distinct()
                .limit(2)
                .toList();

        if (orderIds.isEmpty()) {
            return response(request, null, TriageCategory.MISSING_ORDER_ID,
                    "У повідомленні немає номера замовлення.");
        }
        if (orderIds.size() > 1) {
            return response(request, null, TriageCategory.AMBIGUOUS_ORDER_ID,
                    "У повідомленні є кілька різних номерів замовлення.");
        }

        String orderId = orderIds.getFirst();
        DeliveryEvidence evidence = deliveryLookup.map(lookup -> lookup.lookup(orderId))
                .orElse(DeliveryEvidence.Order.UNVERIFIED);
        DeliveryRules.Decision decision = rules.evaluate(evidence);
        return response(request, orderId, decision.category(), decision.reason());
    }

    private TriageResponse response(TriageRequest request, String orderId, TriageCategory category, String reason) {
        return new TriageResponse(request.ticketId(), orderId, category, reason, category.nextAction(), UUID.randomUUID());
    }
}
