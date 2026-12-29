package iu.wadproject.ims.service;

import iu.wadproject.ims.entity.Product;
import iu.wadproject.ims.entity.enums.LogType;
import iu.wadproject.ims.entity.enums.TransactionType;
import iu.wadproject.ims.repository.ProductRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ProductService {
    private static final BigDecimal PRICE_LIMIT = new BigDecimal("1000000000000000");

    private final ProductRepository repository;

    @Autowired
    private ActivityLogService activityLogService;

    public List<Product> getAllProducts() {
        return repository.findAll();
    }

    public Product saveProduct(Product product) {
        validatePrice(product.getPrice());
        this.saveLog("added", product);

        return repository.save(product);
    }

    public Product getProductById(UUID id) {
        return repository.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
    }

    void adjustStock(UUID id, int quantity, TransactionType type) {
        int updated = type == TransactionType.Import
            ? repository.increaseStock(id, quantity)
            : repository.decreaseStock(id, quantity);

        if (updated == 0) {
            if (!repository.existsById(id)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
            }
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Insufficient stock for product " + id);
        }
    }

    public Product updateProductById(UUID id, Product detail) {
        validatePrice(detail.getPrice());
        Product product = this.getProductById(id);

        product.setCategory(detail.getCategory());
        product.setDescription(detail.getDescription());
        product.setPrice(detail.getPrice());
        product.setProductName(detail.getProductName());
        product.setStockQuantity(detail.getStockQuantity());

        this.saveLog("updated", product);
        
        return this.saveProduct(product);
    }

    public void deleteProductById(UUID id) {
        Product product = this.getProductById(id);

        this.saveLog("deleted", product);

        repository.delete(product);
    }

    private void saveLog(String name, Product product) {
        activityLogService.saveLog(
            LogType.AdjustProduct,
            name + " Product \"" + product.getProductName() + "\""
        );
    }

    private void validatePrice(BigDecimal price) {
        if (price == null || price.stripTrailingZeros().scale() > 4 || price.abs().compareTo(PRICE_LIMIT) >= 0) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Price must fit within 15 integer and 4 decimal digits"
            );
        }
    }
}
