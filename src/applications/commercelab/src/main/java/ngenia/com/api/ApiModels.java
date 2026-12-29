package ngenia.com.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import ngenia.com.domain.Product;
import ngenia.com.domain.PurchaseOrder;

import java.math.BigDecimal;
import java.time.Instant;

/** @author bpabdelkader */
public final class ApiModels {
    private ApiModels() {}

    /** @author bpabdelkader */
    public record CreateOrderRequest(
            @NotBlank String sku,
            @Min(1) @Max(20) int quantity,
            @NotBlank @Email String customerEmail) {}

    /** @author bpabdelkader */
    public record ProductResponse(String sku, String name, BigDecimal unitPrice, int availableUnits) {
        public static ProductResponse from(Product product) {
            return new ProductResponse(product.getSku(), product.getName(),
                    product.getUnitPrice(), product.getStock());
        }
    }

    /** @author bpabdelkader */
    public record InventoryResponse(String sku, int availableUnits) {}

    /** @author bpabdelkader */
    public record OrderResponse(
            String id,
            String customerEmail,
            String sku,
            int quantity,
            BigDecimal totalAmount,
            String status,
            Instant createdAt,
            String paymentReference,
            String trackingNumber) {
        public static OrderResponse from(PurchaseOrder order) {
            return new OrderResponse(order.getId(), order.getCustomerEmail(), order.getSku(),
                    order.getQuantity(), order.getTotalAmount(), order.getStatus().name(),
                    order.getCreatedAt(), order.getPaymentReference(), order.getTrackingNumber());
        }
    }

    /** @author bpabdelkader */
    public record ApiError(String code, String message, Instant timestamp) {
        public static ApiError of(String code, String message) {
            return new ApiError(code, message, Instant.now());
        }
    }
}
