package ngenia.com.service;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.LongCounter;
import io.opentelemetry.api.metrics.DoubleHistogram;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** @author bpabdelkader */
@Component
public class Telemetry {
    private final Tracer tracer = GlobalOpenTelemetry.getTracer("commercelab-business", "1.0.0");
    private final LongCounter ordersCreated = GlobalOpenTelemetry.getMeter("commercelab-business")
            .counterBuilder("commerce.orders.created")
            .setDescription("Number of orders created")
            .build();
    private final LongCounter paymentAttempts = GlobalOpenTelemetry.getMeter("commercelab-business")
            .counterBuilder("commerce.payment.attempts")
            .setDescription("Payment attempts by outcome")
            .build();
    private final DoubleHistogram orderAmount = GlobalOpenTelemetry.getMeter("commercelab-business")
            .histogramBuilder("commerce.order.amount")
            .setUnit("USD")
            .setDescription("Order amount in US dollars")
            .build();

    public <T> T inSpan(String name, Consumer<Span> configure, Supplier<T> action) {
        Span span = tracer.spanBuilder(name).startSpan();
        try (Scope ignored = span.makeCurrent()) {
            configure.accept(span);
            return action.get();
        } catch (RuntimeException exception) {
            span.recordException(exception);
            span.setStatus(StatusCode.ERROR);
            throw exception;
        } finally {
            span.end();
        }
    }

    public <T> T inSpan(String name, Supplier<T> action) {
        return inSpan(name, ignored -> {}, action);
    }

    public void runInSpan(String name, Consumer<Span> configure, Runnable action) {
        inSpan(name, configure, () -> {
            action.run();
            return null;
        });
    }

    public void runInSpan(String name, Runnable action) {
        runInSpan(name, ignored -> {}, action);
    }

    public void orderCreated(long amountInCents) {
        ordersCreated.add(1);
        orderAmount.record(amountInCents / 100.0);
    }

    public void paymentAttempt(String outcome) {
        paymentAttempts.add(1, Attributes.of(AttributeKey.stringKey("outcome"), outcome));
    }
}
