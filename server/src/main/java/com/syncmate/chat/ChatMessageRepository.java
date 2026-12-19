package com.syncmate.chat;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    List<ChatMessage> findTop100ByRoom_IdOrderByIdDesc(Long roomId);
    List<ChatMessage> findByRoom_IdAndIdGreaterThanOrderByIdAsc(Long roomId, Long afterId);
}
