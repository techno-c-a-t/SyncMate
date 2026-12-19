package com.syncmate.room;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface RoomRepository extends JpaRepository<Room, Long> {
    Optional<Room> findByInviteCode(String inviteCode);
    Optional<Room> findFirstByParticipants_IdOrderByIdDesc(Long userId);
    boolean existsByInviteCode(String inviteCode);
    boolean existsByParticipants_Id(Long userId);
    boolean existsByIdAndParticipants_Id(Long roomId, Long userId);

    @Query("SELECT r.inviteCode FROM Room r WHERE r.isPublic = true AND r.entryClosed = false " +
           "AND r.status <> com.syncmate.room.RoomStatus.FINISHED AND SIZE(r.participants) > 0 " +
           "AND (:q IS NULL OR :q = '' OR LOWER(r.title) LIKE LOWER(CONCAT('%', :q, '%')) ESCAPE '\\') " +
           "ORDER BY r.id DESC")
    Page<String> findPublicRoomCodes(@Param("q") String q, Pageable pageable);
}
