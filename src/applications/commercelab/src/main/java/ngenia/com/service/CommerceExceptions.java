package ngenia.com.service;

/** @author bpabdelkader */
public final class CommerceExceptions {
    private CommerceExceptions() {}

    /** @author bpabdelkader */
    public static class ProductNotFoundException extends RuntimeException {
        public ProductNotFoundException(String sku) { super("Product not found: " + sku); }
    }

    /** @author bpabdelkader */
    public static class OrderNotFoundException extends RuntimeException {
        public OrderNotFoundException(String id) { super("Order not found: " + id); }
    }

    /** @author bpabdelkader */
    public static class InsufficientStockException extends RuntimeException {
        public InsufficientStockException(String sku) { super("Insufficient inventory for product: " + sku); }
    }

    /** @author bpabdelkader */
    public static class InvalidOrderStateException extends RuntimeException {
        public InvalidOrderStateException(String message) { super(message); }
    }

    /** @author bpabdelkader */
    public static class PaymentGatewayException extends RuntimeException {
        public PaymentGatewayException(String message) { super(message); }
    }
}
