package iu.wadproject.ims.controller;

import iu.wadproject.ims.dto.request.TransactionRequest;
import iu.wadproject.ims.dto.response.ApiResponse;
import iu.wadproject.ims.entity.enums.TransactionStatus;
import iu.wadproject.ims.service.TransactionService;

import lombok.RequiredArgsConstructor;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/transaction")
@RequiredArgsConstructor
public class TransactionController {
    private final TransactionService service;

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiResponse> handleTransactionError(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode())
            .body(new ApiResponse(exception.getReason(), null));
    }

    @GetMapping
    public ResponseEntity<ApiResponse> getAllTransactions() {
        return ResponseEntity.ok(new ApiResponse("Success", service.getAllTransactions()));
    }

    @PostMapping("/process")
    public ResponseEntity<ApiResponse> processTransaction(@RequestBody TransactionRequest request) {
        UUID id = service.processTransaction(request);
        return ResponseEntity.ok(new ApiResponse("Pending transaction created", id));
    }

    public record StatusRequest(TransactionStatus status) {}

    @PatchMapping("/{id}/status")
    public ResponseEntity<ApiResponse> updateStatus(@PathVariable UUID id, @RequestBody StatusRequest request) {
        service.updateStatus(id, request.status());
        return ResponseEntity.ok(new ApiResponse("Transaction status updated", request.status()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse> getTransactionById(@PathVariable UUID id) {
        return ResponseEntity.ok(new ApiResponse("Success", service.getTransactionById(id)));
    }
}
