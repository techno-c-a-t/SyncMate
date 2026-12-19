package com.syncmate.room;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RoomInviteRepository extends JpaRepository<RoomInvite, Long> {
    List<RoomInvite> findByRecipient_IdAndStatusOrderByCreatedAtDesc(Long recipientId, InviteStatus status);
    boolean existsByRoom_IdAndRecipient_IdAndStatus(Long roomId, Long recipientId, InviteStatus status);
}
