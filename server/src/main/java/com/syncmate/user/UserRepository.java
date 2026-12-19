package com.syncmate.user;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByUsername(String username);
    boolean existsByUsername(String username);
    Optional<User> findByGoogleSub(String googleSub);
    Optional<User> findByEmailIgnoreCase(String email);

    @Query("SELECT u FROM User u WHERE u.id <> :excludeUserId AND " +
           "(LOWER(u.username) LIKE LOWER(CONCAT('%', :q, '%')) ESCAPE '\\' OR " +
           "LOWER(COALESCE(u.displayName, '')) LIKE LOWER(CONCAT('%', :q, '%')) ESCAPE '\\') " +
           "ORDER BY u.username ASC")
    List<User> searchUsers(@Param("q") String q, @Param("excludeUserId") Long excludeUserId, Pageable pageable);

    @Query("SELECT u FROM User u WHERE u.id <> :excludeUserId ORDER BY u.username ASC")
    List<User> findOtherUsers(@Param("excludeUserId") Long excludeUserId, Pageable pageable);
}
