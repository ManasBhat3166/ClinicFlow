package com.clinic.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import com.clinic.entity.User;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByClinicIdAndMobile(Long clinicId, String mobile);

    // Serialize linked-doctor edits with StaffService's password reset.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findLockedById(@Param("id") Long id);
}