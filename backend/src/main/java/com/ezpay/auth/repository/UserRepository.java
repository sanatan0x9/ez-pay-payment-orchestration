package com.ezpay.auth.repository;

import com.ezpay.auth.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByEmailIgnoreCase(String email);
    Optional<User> findByUpiHandleIgnoreCase(String upiHandle);
    boolean existsByEmailIgnoreCase(String email);
    boolean existsByUpiHandleIgnoreCase(String upiHandle);
}
