package iu.wadproject.ims.entity;

import java.time.LocalDate;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIdentityInfo;
import com.fasterxml.jackson.annotation.ObjectIdGenerators;
import iu.wadproject.ims.entity.enums.TransactionType;
import iu.wadproject.ims.entity.enums.TransactionStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.ColumnDefault;

@Entity
@Getter @Setter @NoArgsConstructor @AllArgsConstructor
@JsonIdentityInfo(generator = ObjectIdGenerators.PropertyGenerator.class, property = "transactionId")
public class Transaction {
    @Id @GeneratedValue
    private UUID transactionId;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private TransactionType type;

    // Existing rows already affected inventory when they were created.
    @Column(nullable = false)
    @ColumnDefault("'Completed'")
    @Enumerated(EnumType.STRING)
    private TransactionStatus status = TransactionStatus.Pending;

    @Column(nullable = false)
    private LocalDate date = LocalDate.now();

    @ManyToOne
    @JoinColumn(name = "userId", nullable = false)
    private User user;

    @ManyToOne
    @JoinColumn(name = "supplierId")
    private Supplier supplier = null;

    @ManyToOne
    @JoinColumn(name = "buyerId")
    private Buyer buyer = null;

    private String note = null;

    @OneToMany(mappedBy = "transaction")
    private List<TransactionDetail> transactionDetails = new ArrayList<>();
}
