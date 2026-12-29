package iu.wadproject.ims.service;

import iu.wadproject.ims.dto.request.TransactionRequest;
import iu.wadproject.ims.entity.*;
import iu.wadproject.ims.entity.enums.LogType;
import iu.wadproject.ims.entity.enums.TransactionStatus;
import iu.wadproject.ims.entity.enums.TransactionType;
import iu.wadproject.ims.repository.*;
import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TransactionService {
    private final TransactionRepository repository;

    @Autowired
    private ProductService productService;

    @Autowired
    private TransactionDetailService transactionDetailService;

    @Autowired
    private ActivityLogService activityLogService;

    @Autowired
    private UserService userService;

    public List<Transaction> getAllTransactions() {
        return repository.findAll();
    }

    @Transactional
    public UUID processTransaction(TransactionRequest request) {
        if (request.getTransactionType() == null || request.getDetails() == null || request.getDetails().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Transaction type and items are required");
        }
        if (request.getTransactionType() == TransactionType.Import
            && (request.getSupplier() == null || request.getSupplier().getSupplierId() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A supplier is required for imports");
        }
        if (request.getTransactionType() == TransactionType.Export
            && (request.getBuyer() == null || request.getBuyer().getBuyerId() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A buyer is required for exports");
        }
        for (var detail : request.getDetails()) {
            if (detail == null || detail.getProduct() == null || detail.getProduct().getProductId() == null
                || detail.getUnitPriceType() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each item requires a product and currency");
            }
            if (detail.getQuantity() == null || detail.getQuantity() <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Quantity must be greater than zero");
            }
        }

        Transaction transaction = new Transaction();

        transaction.setType(request.getTransactionType());
        transaction.setUser(userService.getCurrentUser());
        transaction.setSupplier(request.getSupplier());
        transaction.setBuyer(request.getBuyer());
        transaction.setNote(request.getNote());

        Transaction savedTransaction = repository.save(transaction);

        request.getDetails().forEach(detail -> {
            Product product = productService.getProductById(detail.getProduct().getProductId());

            TransactionDetail transactionDetail = new TransactionDetail();

            transactionDetail.setTransaction(savedTransaction);
            transactionDetail.setProduct(product);
            transactionDetail.setQuantity(detail.getQuantity());
            transactionDetail.setUnitPrice(product.getPrice());
            transactionDetail.setUnitPriceType(detail.getUnitPriceType());

            TransactionDetail savedDetail = transactionDetailService.saveTransactionDetail(transactionDetail);
            // maintain bi-directional relationship in memory so later reads/counts work
            savedTransaction.getTransactionDetails().add(savedDetail);
        });

        saveLog(savedTransaction, "created pending");
        return savedTransaction.getTransactionId();
    }

    @Transactional
    public void updateStatus(UUID id, TransactionStatus target) {
        if (target == null || target == TransactionStatus.Pending) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose Completed or Cancelled");
        }

        Transaction transaction = repository.findByTransactionId(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found"));
        if (transaction.getStatus() == target) {
            return;
        }
        if (transaction.getStatus() != TransactionStatus.Pending) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only pending transactions can change status");
        }

        if (target == TransactionStatus.Completed) {
            for (TransactionDetail detail : transaction.getTransactionDetails()) {
                productService.adjustStock(detail.getProduct().getProductId(), detail.getQuantity(), transaction.getType());
            }
        }
        transaction.setStatus(target);
        saveLog(transaction, target == TransactionStatus.Completed ? "completed" : "cancelled");
    }

    public Transaction getTransactionById(UUID id) {
        return repository.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found"));
    }

    private void saveLog(Transaction transaction, String action) {
        activityLogService.saveLog(LogType.Transaction,
            action + " " + transaction.getType() + " transaction " + transaction.getTransactionId());
    }
}
