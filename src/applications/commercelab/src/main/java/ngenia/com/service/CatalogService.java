package ngenia.com.service;

import ngenia.com.domain.Product;
import ngenia.com.repository.ProductRepository;
import org.springframework.stereotype.Service;

import java.util.List;

import static ngenia.com.service.CommerceExceptions.ProductNotFoundException;

/** @author bpabdelkader */
@Service
public class CatalogService {
    private final ProductRepository products;
    private final Telemetry telemetry;

    public CatalogService(ProductRepository products, Telemetry telemetry) {
        this.products = products;
        this.telemetry = telemetry;
    }

    public List<Product> listProducts() {
        return telemetry.inSpan("catalog.list_products", products::findAll);
    }

    public Product getProduct(String sku) {
        return telemetry.inSpan("catalog.get_product", span -> span.setAttribute("product.sku", sku),
                () -> products.findById(sku).orElseThrow(() -> new ProductNotFoundException(sku)));
    }

    public int getStock(String sku) {
        return telemetry.inSpan("catalog.get_stock", span -> span.setAttribute("product.sku", sku),
                () -> getProduct(sku).getStock());
    }
}
