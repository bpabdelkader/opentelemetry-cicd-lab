package ngenia.com.service;

import ngenia.com.domain.OrderStatus;
import ngenia.com.domain.Product;
import ngenia.com.domain.PurchaseOrder;
import ngenia.com.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

import static ngenia.com.service.CommerceExceptions.InvalidOrderStateException;
import static ngenia.com.service.CommerceExceptions.OrderNotFoundException;

/** @author bpabdelkader */
@Service
public class OrderService {
    private final OrderRepository orders;
    private final CatalogService catalog;
    private final InventoryService inventory;
    private final PaymentGateway payments;
    private final ShippingService shipping;
    private final Telemetry telemetry;

    public OrderService(OrderRepository orders, CatalogService catalog, InventoryService inventory,
                        PaymentGateway payments, ShippingService shipping, Telemetry telemetry) {
        this.orders = orders;
        this.catalog = catalog;
        this.inventory = inventory;
        this.payments = payments;
        this.shipping = shipping;
        this.telemetry = telemetry;
    }

    @Transactional
    public PurchaseOrder create(String sku, int quantity, String customerEmail) {
        if (quantity < 1 || quantity > 20) {
            throw new IllegalArgumentException("Quantity must be between 1 and 20");
        }
        return telemetry.inSpan("order.create", span -> {
            span.setAttribute("product.sku", sku);
            span.setAttribute("order.quantity", quantity);
        }, () -> {
            Product product = catalog.getProduct(sku);
            inventory.reserve(sku, quantity);
            BigDecimal total = product.getUnitPrice()
                    .multiply(BigDecimal.valueOf(quantity))
                    .setScale(2, RoundingMode.HALF_UP);
            PurchaseOrder order = new PurchaseOrder(UUID.randomUUID().toString(), customerEmail,
                    sku, quantity, total);
            PurchaseOrder saved = orders.save(order);
            telemetry.orderCreated(total.movePointRight(2).longValue());
            return saved;
        });
    }

    public PurchaseOrder get(String id) {
        return telemetry.inSpan("order.get", span -> span.setAttribute("order.id", id),
                () -> orders.findById(id).orElseThrow(() -> new OrderNotFoundException(id)));
    }

    public List<PurchaseOrder> list() {
        return telemetry.inSpan("order.list", orders::findAll);
    }

    public PurchaseOrder pay(String id, boolean simulateFailure, int delayMs) {
        return telemetry.inSpan("order.pay", span -> {
            span.setAttribute("order.id", id);
            span.setAttribute("payment.simulate_failure", simulateFailure);
        }, () -> {
            PurchaseOrder order = get(id);
            if (order.getStatus() != OrderStatus.CREATED && order.getStatus() != OrderStatus.PAYMENT_FAILED) {
                throw new InvalidOrderStateException("Order cannot be paid from status " + order.getStatus());
            }
            try {
                order.setPaymentReference(payments.authorize(order, simulateFailure, delayMs));
                order.setStatus(OrderStatus.PAID);
            } catch (CommerceExceptions.PaymentGatewayException exception) {
                order.setStatus(OrderStatus.PAYMENT_FAILED);
                orders.save(order);
                throw exception;
            }
            return orders.save(order);
        });
    }

    public PurchaseOrder ship(String id, int delayMs) {
        return telemetry.inSpan("order.ship", span -> span.setAttribute("order.id", id), () -> {
            PurchaseOrder order = get(id);
            if (order.getStatus() != OrderStatus.PAID) {
                throw new InvalidOrderStateException("An order must be paid before it can be shipped");
            }
            order.setTrackingNumber(shipping.createLabel(order, delayMs));
            order.setStatus(OrderStatus.SHIPPED);
            return orders.save(order);
        });
    }
}
