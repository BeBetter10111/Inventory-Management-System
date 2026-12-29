package iu.wadproject.ims.repository;

import iu.wadproject.ims.entity.Product;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface ProductRepository extends JpaRepository<Product, UUID> {
    @Modifying
    @Query("""
        update Product p set p.stockQuantity = p.stockQuantity + :quantity
        where p.productId = :id
        """)
    int increaseStock(@Param("id") UUID id, @Param("quantity") int quantity);

    @Modifying
    @Query("""
        update Product p set p.stockQuantity = p.stockQuantity - :quantity
        where p.productId = :id and p.stockQuantity >= :quantity
        """)
    int decreaseStock(@Param("id") UUID id, @Param("quantity") int quantity);
}
