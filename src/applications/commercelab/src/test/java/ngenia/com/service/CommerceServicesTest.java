package ngenia.com.service;

import ngenia.com.domain.OrderStatus;
import ngenia.com.domain.Product;
import ngenia.com.domain.PurchaseOrder;
import ngenia.com.repository.OrderRepository;
import ngenia.com.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** @author bpabdelkader */
class CommerceServicesTest {
    private ProductRepository products;
    private OrderRepository orders;
    private CatalogService catalog;
    private InventoryService inventory;
    private OrderService service;

    @BeforeEach
    void setUp() {
        products = repository(ProductRepository.class, Product::getSku);
        orders = repository(OrderRepository.class, PurchaseOrder::getId);
        Telemetry telemetry = new Telemetry();
        catalog = new CatalogService(products, telemetry);
        inventory = new InventoryService(products, telemetry);
        service = new OrderService(orders, catalog, inventory, new PaymentGateway(telemetry),
                new ShippingService(telemetry), telemetry);
        products.save(new Product("book-otel", "Livre", new BigDecimal("39.90"), 5));
    }

    @Test
    void readsProductAndStock() {
        assertEquals("Livre", catalog.getProduct("book-otel").getName());
        assertEquals(5, catalog.getStock("book-otel"));
    }

    @Test
    void rejectsUnknownProduct() {
        assertThrows(CommerceExceptions.ProductNotFoundException.class, () -> catalog.getProduct("missing"));
    }

    @Test
    void reservesAvailableStock() {
        inventory.reserve("book-otel", 2);
        assertEquals(3, catalog.getStock("book-otel"));
    }

    @Test
    void refusesInsufficientStock() {
        assertThrows(CommerceExceptions.InsufficientStockException.class, () -> inventory.reserve("book-otel", 6));
        assertEquals(5, catalog.getStock("book-otel"));
    }

    @Test
    void createsPaysAndShipsOrder() {
        PurchaseOrder order = service.create("book-otel", 2, "learner@example.test");
        assertNotNull(order.getId());
        assertEquals(new BigDecimal("79.80"), order.getTotalAmount());
        assertEquals(OrderStatus.CREATED, order.getStatus());
        assertEquals(3, catalog.getStock("book-otel"));

        assertEquals(OrderStatus.PAID, service.pay(order.getId(), false, 0).getStatus());
        assertNotNull(order.getPaymentReference());
        assertEquals(OrderStatus.SHIPPED, service.ship(order.getId(), 0).getStatus());
        assertNotNull(order.getTrackingNumber());
    }

    @Test
    void rejectsInvalidQuantityAndUnpaidShipping() {
        assertThrows(IllegalArgumentException.class, () -> service.create("book-otel", 0, "learner@example.test"));
        PurchaseOrder order = service.create("book-otel", 1, "learner@example.test");
        assertThrows(CommerceExceptions.InvalidOrderStateException.class, () -> service.ship(order.getId(), 0));
    }

    @Test
    void recordsPaymentFailure() {
        PurchaseOrder order = service.create("book-otel", 1, "learner@example.test");
        assertThrows(CommerceExceptions.PaymentGatewayException.class, () -> service.pay(order.getId(), true, 0));
        assertEquals(OrderStatus.PAYMENT_FAILED, service.get(order.getId()).getStatus());
    }

    private static <T, R> R repository(Class<R> type, Function<T, String> id) {
        Map<String, T> rows = new HashMap<>();
        Object proxy = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (object, method, args) -> {
            return switch (method.getName()) {
                case "findById" -> Optional.ofNullable(rows.get((String) args[0]));
                case "findAll" -> new ArrayList<>(rows.values());
                case "save" -> {
                    @SuppressWarnings("unchecked") T value = (T) args[0];
                    rows.put(id.apply(value), value);
                    yield value;
                }
                case "toString" -> "InMemoryRepository<" + type.getSimpleName() + ">";
                case "hashCode" -> System.identityHashCode(object);
                case "equals" -> object == args[0];
                default -> throw new UnsupportedOperationException(method.getName());
            };
        });
        return type.cast(proxy);
    }
}
