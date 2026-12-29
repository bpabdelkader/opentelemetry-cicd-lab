package ngenia.com.service;

import ngenia.com.domain.PurchaseOrder;
import org.springframework.stereotype.Component;

import java.util.UUID;

import static ngenia.com.service.CommerceExceptions.PaymentGatewayException;

/** @author bpabdelkader */
@Component
public class PaymentGateway {
    private final Telemetry telemetry;

    public PaymentGateway(Telemetry telemetry) {
        this.telemetry = telemetry;
    }

    public String authorize(PurchaseOrder order, boolean simulateFailure, int delayMs) {
        return telemetry.inSpan("payment.authorize", span -> {
            span.setAttribute("order.id", order.getId());
            span.setAttribute("payment.provider", "training-gateway");
            span.setAttribute("payment.amount", order.getTotalAmount().doubleValue());
        }, () -> {
            pause(delayMs);
            if (simulateFailure) {
                telemetry.paymentAttempt("failure");
                throw new PaymentGatewayException("Simulated payment gateway decline");
            }
            telemetry.paymentAttempt("success");
            return "pay_" + UUID.randomUUID().toString().substring(0, 12);
        });
    }

    private void pause(int delayMs) {
        try {
            Thread.sleep(Math.max(0, Math.min(delayMs, 3000)));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new PaymentGatewayException("Payment request interrupted");
        }
    }
}
