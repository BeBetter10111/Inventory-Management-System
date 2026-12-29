package iu.wadproject.ims;

import iu.wadproject.ims.dto.request.TransactionDetailRequest;
import iu.wadproject.ims.dto.request.TransactionRequest;
import iu.wadproject.ims.entity.*;
import iu.wadproject.ims.entity.enums.TransactionStatus;
import iu.wadproject.ims.entity.enums.TransactionType;
import iu.wadproject.ims.entity.enums.UnitPriceType;
import iu.wadproject.ims.repository.*;
import iu.wadproject.ims.service.ProductService;
import iu.wadproject.ims.service.TransactionService;
import iu.wadproject.ims.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:stock;MODE=MySQL;NON_KEYWORDS=USER",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.sql.init.mode=never",
    "spring.jpa.hibernate.ddl-auto=create-drop"
})
class TransactionServiceTests {
    @Autowired private TransactionService service;
    @Autowired private ProductService productService;
    @Autowired private ProductRepository products;
    @Autowired private TransactionRepository transactions;
    @Autowired private TransactionDetailRepository details;
    @Autowired private ActivityLogRepository logs;
    @Autowired private UserRepository users;
    @Autowired private BuyerRepository buyers;
    @Autowired private SupplierRepository suppliers;
    @Autowired private CategoryRepository categories;
    @MockitoBean private UserService userService;

    private Product product;
    private Buyer buyer;
    private Supplier supplier;

    @BeforeEach
    void setUp() {
        User user = new User();
        user.setUsername(UUID.randomUUID().toString());
        user.setFullName("Staff");
        user.setPassword("password");
        user.setPhoneNumber("123");
        user.setEmail("staff@example.com");
        when(userService.getCurrentUser()).thenReturn(users.save(user));
        buyer = buyers.save(new Buyer(null, "Buyer", "Address"));
        supplier = suppliers.save(new Supplier(null, "Supplier", "Contact", "Address"));
        Category category = categories.save(new Category(null, "Category", "Unit"));
        product = products.save(new Product(null, "Product", "Description", BigDecimal.ONE, 10, category, null));
    }

    @Test
    void concurrentExportsDeductStockOnlyOnceWhenThereIsNotEnoughForBoth() throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        UUID firstId = service.processTransaction(request(TransactionType.Export, 7));
        UUID secondId = service.processTransaction(request(TransactionType.Export, 7));
        assertEquals(10, stock());
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> completeAfterBarrier(start, firstId));
            var second = executor.submit(() -> completeAfterBarrier(start, secondId));
            assertEquals(1, first.get(10, TimeUnit.SECONDS) + second.get(10, TimeUnit.SECONDS));
        }
        assertEquals(3, stock());
        assertNotEquals(status(firstId), status(secondId));
    }

    private int completeAfterBarrier(CyclicBarrier start, UUID id) throws Exception {
        start.await(5, TimeUnit.SECONDS);
        try {
            service.updateStatus(id, TransactionStatus.Completed);
            return 1;
        } catch (ResponseStatusException exception) {
            assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
            return 0;
        }
    }

    @Test
    void insufficientStockOnSecondLineRollsBackEntireTransaction() {
        UUID id = service.processTransaction(request(TransactionType.Export, 6, 5));
        long transactionCount = transactions.count();
        long detailCount = details.count();
        long logCount = logs.count();
        var error = assertThrows(ResponseStatusException.class, () -> service.updateStatus(id, TransactionStatus.Completed));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(TransactionStatus.Pending, status(id));
        assertEquals(10, stock());
        assertEquals(transactionCount, transactions.count());
        assertEquals(detailCount, details.count());
        assertEquals(logCount, logs.count());
    }

    @Test
    void rejectsInvalidQuantitiesForBothTransactionTypes() {
        for (TransactionType type : TransactionType.values()) {
            for (Integer quantity : new Integer[]{null, 0, -1}) {
                var request = request(type, quantity);
                var error = assertThrows(ResponseStatusException.class, () -> service.processTransaction(request));
                assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
            }
        }
        assertEquals(10, stock());
    }

    @Test
    void priceChangesOnlyAffectNewTransactions() {
        product.setPrice(new BigDecimal("12.3456"));
        products.save(product);
        var export = request(TransactionType.Export, 3);
        Product submittedProduct = new Product();
        submittedProduct.setProductId(product.getProductId());
        submittedProduct.setPrice(new BigDecimal("99.00"));
        export.getDetails().getFirst().setProduct(submittedProduct);
        UUID exportId = service.processTransaction(export);

        Product updated = products.findById(product.getProductId()).orElseThrow();
        updated.setPrice(new BigDecimal("20.00"));
        products.save(updated);
        service.updateStatus(exportId, TransactionStatus.Completed);
        service.processTransaction(request(TransactionType.Import, 2));

        var lines = details.findAll().stream()
            .filter(line -> line.getProduct().getProductId().equals(product.getProductId()))
            .toList();
        assertEquals(2, lines.size());
        var exported = lines.stream().filter(line -> line.getQuantity() == 3).findFirst().orElseThrow();
        assertEquals(new BigDecimal("12.3456"), exported.getUnitPrice());
        assertEquals(new BigDecimal("37.0368"), exported.getSubtotal());
        var imported = lines.stream().filter(line -> line.getQuantity() == 2).findFirst().orElseThrow();
        assertEquals(new BigDecimal("20.0000"), imported.getUnitPrice());
        assertEquals(new BigDecimal("40.0000"), imported.getSubtotal());
    }

    @Test
    void rejectsPricesThatWouldBeRoundedOrOverflow() {
        product.setPrice(new BigDecimal("0.00001"));
        var tooPrecise = assertThrows(ResponseStatusException.class, () -> productService.saveProduct(product));
        assertEquals(HttpStatus.BAD_REQUEST, tooPrecise.getStatusCode());

        product.setPrice(new BigDecimal("1000000000000000"));
        var tooLarge = assertThrows(ResponseStatusException.class,
            () -> productService.updateProductById(product.getProductId(), product));
        assertEquals(HttpStatus.BAD_REQUEST, tooLarge.getStatusCode());
        assertEquals(new BigDecimal("1.0000"), products.findById(product.getProductId()).orElseThrow().getPrice());
    }

    @Test
    void missingHistoricalPriceDoesNotUseCurrentProductPrice() {
        TransactionDetail legacy = new TransactionDetail();
        legacy.setProduct(product);
        legacy.setQuantity(2);
        assertNull(legacy.getUnitPrice());
        assertNull(legacy.getSubtotal());
    }

    @Test
    void canExportAllStockAndThenImport() {
        UUID exportId = service.processTransaction(request(TransactionType.Export, 10));
        assertEquals(TransactionStatus.Pending, status(exportId));
        assertEquals(10, stock());
        service.updateStatus(exportId, TransactionStatus.Completed);
        assertEquals(TransactionStatus.Completed, status(exportId));
        assertEquals(0, stock());
        UUID importId = service.processTransaction(request(TransactionType.Import, 4));
        assertEquals(0, stock());
        service.updateStatus(importId, TransactionStatus.Completed);
        assertEquals(4, stock());
    }

    @Test
    void cancelledTransactionsKeepTheirItemsAndCannotBeCompleted() {
        for (TransactionType type : TransactionType.values()) {
            UUID id = service.processTransaction(request(type, 3));
            service.updateStatus(id, TransactionStatus.Cancelled);
            assertEquals(TransactionStatus.Cancelled, status(id));
            var error = assertThrows(ResponseStatusException.class, () -> service.updateStatus(id, TransactionStatus.Completed));
            assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
            assertEquals(10, stock());
        }
    }

    @Test
    void concurrentConfirmationsOfOneTransactionApplyStockOnce() throws Exception {
        UUID id = service.processTransaction(request(TransactionType.Export, 3));
        long before = logs.count();
        CyclicBarrier start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> completeAfterBarrier(start, id));
            var second = executor.submit(() -> completeAfterBarrier(start, id));
            assertEquals(1, first.get(10, TimeUnit.SECONDS));
            assertEquals(1, second.get(10, TimeUnit.SECONDS));
        }
        assertEquals(7, stock());
        assertEquals(before + 1, logs.count());
        var error = assertThrows(ResponseStatusException.class, () -> service.updateStatus(id, TransactionStatus.Cancelled));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(TransactionStatus.Completed, status(id));
        assertEquals(7, stock());
    }

    private TransactionStatus status(UUID id) {
        return service.getTransactionById(id).getStatus();
    }

    private int stock() {
        return products.findById(product.getProductId()).orElseThrow().getStockQuantity();
    }

    private TransactionRequest request(TransactionType type, Integer... quantities) {
        TransactionRequest request = new TransactionRequest();
        request.setTransactionType(type);
        request.setBuyer(type == TransactionType.Export ? buyer : null);
        request.setSupplier(type == TransactionType.Import ? supplier : null);
        request.setDetails(new ArrayList<>());
        for (Integer quantity : quantities) {
            TransactionDetailRequest detail = new TransactionDetailRequest();
            detail.setProduct(product);
            detail.setQuantity(quantity);
            detail.setUnitPriceType(UnitPriceType.VND);
            request.getDetails().add(detail);
        }
        return request;
    }
}
