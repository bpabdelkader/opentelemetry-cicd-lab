package ngenia.com.service;

import ngenia.com.domain.PurchaseOrder;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** @author bpabdelkader */
@Component
public class ShippingService {
    private final Telemetry telemetry;

    public ShippingService(Telemetry telemetry) {
        this.telemetry = telemetry;
    }

    public String createLabel(PurchaseOrder order, int delayMs) {
        return telemetry.inSpan("shipping.create_label", span -> {
            span.setAttribute("order.id", order.getId());
            span.setAttribute("shipping.provider", "training-carrier");
        }, () -> {
            try {
                Thread.sleep(Math.max(0, Math.min(delayMs, 3000)));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Label creation interrupted", exception);
            }
            return "trk_" + UUID.randomUUID().toString().substring(0, 12);
        });
    }
}
