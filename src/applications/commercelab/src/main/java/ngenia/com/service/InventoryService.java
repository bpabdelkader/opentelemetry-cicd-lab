package ngenia.com.service;

import ngenia.com.domain.Product;
import ngenia.com.repository.ProductRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static ngenia.com.service.CommerceExceptions.InsufficientStockException;
import static ngenia.com.service.CommerceExceptions.ProductNotFoundException;

/** @author bpabdelkader */
@Service
public class InventoryService {
    private final ProductRepository products;
    private final Telemetry telemetry;

    public InventoryService(ProductRepository products, Telemetry telemetry) {
        this.products = products;
        this.telemetry = telemetry;
    }

    @Transactional
    public void reserve(String sku, int quantity) {
        telemetry.runInSpan("inventory.reserve", span -> {
            span.setAttribute("product.sku", sku);
            span.setAttribute("order.quantity", quantity);
        }, () -> {
            Product product = products.findById(sku).orElseThrow(() -> new ProductNotFoundException(sku));
            if (product.getStock() < quantity) {
                throw new InsufficientStockException(sku);
            }
            product.setStock(product.getStock() - quantity);
            products.save(product);
        });
    }
}
