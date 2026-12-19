package com.syncmate.friend;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FriendshipRepository extends JpaRepository<Friendship, Long> {

    @Query("SELECT f FROM Friendship f WHERE " +
           "(f.requester.id = :userA AND f.addressee.id = :userB) OR " +
           "(f.requester.id = :userB AND f.addressee.id = :userA)")
    Optional<Friendship> findBetweenUsers(@Param("userA") Long userA, @Param("userB") Long userB);

    @Query("SELECT f FROM Friendship f WHERE f.status = com.syncmate.friend.FriendshipStatus.ACCEPTED AND " +
           "(f.requester.id = :userId OR f.addressee.id = :userId) ORDER BY f.updatedAt DESC")
    List<Friendship> findAcceptedForUser(@Param("userId") Long userId);

    List<Friendship> findByAddressee_IdAndStatusOrderByCreatedAtDesc(Long addresseeId, FriendshipStatus status);

    List<Friendship> findByRequester_IdAndStatusOrderByCreatedAtDesc(Long requesterId, FriendshipStatus status);

    @Query("SELECT COUNT(f) > 0 FROM Friendship f WHERE f.status = com.syncmate.friend.FriendshipStatus.ACCEPTED AND " +
           "((f.requester.id = :userA AND f.addressee.id = :userB) OR " +
           "(f.requester.id = :userB AND f.addressee.id = :userA))")
    boolean existsAcceptedFriendship(@Param("userA") Long userA, @Param("userB") Long userB);
}
