package ngenia.com.api;

import jakarta.validation.Valid;
import ngenia.com.domain.Product;
import ngenia.com.domain.PurchaseOrder;
import ngenia.com.service.CatalogService;
import ngenia.com.service.OrderService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

import static ngenia.com.api.ApiModels.*;

/** @author bpabdelkader */
@RestController
@RequestMapping("/api")
public class CommerceController {
    private final CatalogService catalog;
    private final OrderService orders;

    public CommerceController(CatalogService catalog, OrderService orders) {
        this.catalog = catalog;
        this.orders = orders;
    }

    @GetMapping("/products")
    public List<ProductResponse> products() {
        return catalog.listProducts().stream().map(ProductResponse::from).toList();
    }

    @GetMapping("/products/{sku}")
    public ProductResponse product(@PathVariable String sku) {
        return ProductResponse.from(catalog.getProduct(sku));
    }

    @GetMapping("/inventory/{sku}")
    public InventoryResponse inventory(@PathVariable String sku) {
        return new InventoryResponse(sku, catalog.getStock(sku));
    }

    @PostMapping("/orders")
    public ResponseEntity<OrderResponse> createOrder(@Valid @RequestBody CreateOrderRequest request) {
        PurchaseOrder order = orders.create(request.sku(), request.quantity(), request.customerEmail());
        return ResponseEntity.created(URI.create("/api/orders/" + order.getId()))
                .body(OrderResponse.from(order));
    }

    @GetMapping("/orders")
    public List<OrderResponse> orders() {
        return orders.list().stream().map(OrderResponse::from).toList();
    }

    @GetMapping("/orders/{id}")
    public OrderResponse order(@PathVariable String id) {
        return OrderResponse.from(orders.get(id));
    }

    @PostMapping("/orders/{id}/pay")
    public OrderResponse pay(@PathVariable String id,
                             @RequestParam(defaultValue = "false") boolean simulateFailure,
                             @RequestParam(defaultValue = "250") int delayMs) {
        return OrderResponse.from(orders.pay(id, simulateFailure, delayMs));
    }

    @PostMapping("/orders/{id}/ship")
    public OrderResponse ship(@PathVariable String id,
                              @RequestParam(defaultValue = "180") int delayMs) {
        return OrderResponse.from(orders.ship(id, delayMs));
    }
}
