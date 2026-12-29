package ngenia.com.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/** @author bpabdelkader */
@Entity
@Table(name = "purchase_orders")
public class PurchaseOrder {
    @Id
    @Column(length = 36)
    private String id;

    @Column(nullable = false, length = 254)
    private String customerEmail;

    @Column(nullable = false, length = 64)
    private String sku;

    @Column(nullable = false)
    private int quantity;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal totalAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private OrderStatus status;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(length = 64)
    private String paymentReference;

    @Column(length = 64)
    private String trackingNumber;

    protected PurchaseOrder() {}

    public PurchaseOrder(String id, String customerEmail, String sku, int quantity, BigDecimal totalAmount) {
        this.id = id;
        this.customerEmail = customerEmail;
        this.sku = sku;
        this.quantity = quantity;
        this.totalAmount = totalAmount;
        this.status = OrderStatus.CREATED;
        this.createdAt = Instant.now();
    }

    public String getId() { return id; }
    public String getCustomerEmail() { return customerEmail; }
    public String getSku() { return sku; }
    public int getQuantity() { return quantity; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public OrderStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public String getPaymentReference() { return paymentReference; }
    public String getTrackingNumber() { return trackingNumber; }
    public void setStatus(OrderStatus status) { this.status = status; }
    public void setPaymentReference(String paymentReference) { this.paymentReference = paymentReference; }
    public void setTrackingNumber(String trackingNumber) { this.trackingNumber = trackingNumber; }
}
