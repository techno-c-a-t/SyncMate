package com.syncmate.chat;

import com.syncmate.chat.dto.ChatMessageResponse;
import com.syncmate.room.Room;
import com.syncmate.room.RoomRepository;
import com.syncmate.room.exception.RoomAccessDeniedException;
import com.syncmate.room.exception.RoomNotFoundException;
import com.syncmate.user.User;
import com.syncmate.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ChatMessageRepository chatMessageRepository;
    private final RoomRepository roomRepository;
    private final UserRepository userRepository;
    private final TransactionTemplate transactionTemplate;

    public ChatService(
            ChatMessageRepository chatMessageRepository,
            RoomRepository roomRepository,
            UserRepository userRepository
    ) {
        this(chatMessageRepository, roomRepository, userRepository, null);
    }

    @Autowired
    public ChatService(
            ChatMessageRepository chatMessageRepository,
            RoomRepository roomRepository,
            UserRepository userRepository,
            TransactionTemplate transactionTemplate
    ) {
        this.chatMessageRepository = chatMessageRepository;
        this.roomRepository = roomRepository;
        this.userRepository = userRepository;
        this.transactionTemplate = transactionTemplate;
    }

    @Transactional(readOnly = true)
    public List<ChatMessageResponse> getMessages(Long roomId, Long userId, Long afterId) {
        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        if (!room.getParticipants().contains(user)) {
            throw new RoomAccessDeniedException("Чат доступен только участникам комнаты");
        }

        if (afterId != null && afterId > 0) {
            return chatMessageRepository.findByRoom_IdAndIdGreaterThanOrderByIdAsc(roomId, afterId)
                    .stream()
                    .map(ChatMessageResponse::fromEntity)
                    .toList();
        }

        List<ChatMessage> recentDesc = new ArrayList<>(chatMessageRepository.findTop100ByRoom_IdOrderByIdDesc(roomId));
        Collections.reverse(recentDesc);
        return recentDesc.stream().map(ChatMessageResponse::fromEntity).toList();
    }

    public ChatMessageResponse sendMessage(Long roomId, Long userId, String content) {
        return sendMessage(roomId, userId, content, null);
    }

    public ChatMessageResponse sendMessage(Long roomId, Long userId, String content, String clientMessageId) {
        String normalizedClientId = (clientMessageId != null && !clientMessageId.isBlank())
                ? clientMessageId.trim()
                : null;
        if (transactionTemplate == null) {
            return sendMessageTx(roomId, userId, content, normalizedClientId);
        }
        try {
            return transactionTemplate.execute(status -> sendMessageTx(roomId, userId, content, normalizedClientId));
        } catch (DataIntegrityViolationException ex) {
            if (normalizedClientId == null) {
                throw ex;
            }
            return transactionTemplate.execute(status ->
                    chatMessageRepository.findByRoom_IdAndSender_IdAndClientMessageId(roomId, userId, normalizedClientId)
                            .map(ChatMessageResponse::fromEntity)
                            .orElseThrow(() -> ex)
            );
        }
    }

    private ChatMessageResponse sendMessageTx(Long roomId, Long userId, String content, String normalizedClientId) {
        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        if (!room.getParticipants().contains(user)) {
            throw new RoomAccessDeniedException("Отправлять сообщения могут только участники комнаты");
        }

        if (normalizedClientId != null) {
            Optional<ChatMessage> existing = chatMessageRepository
                    .findByRoom_IdAndSender_IdAndClientMessageId(roomId, userId, normalizedClientId);
            if (existing.isPresent()) {
                log.debug("Idempotent chat retry matched existing msg: roomId={}, msgId={}, clientMessageId={}",
                        roomId, existing.get().getId(), normalizedClientId);
                return ChatMessageResponse.fromEntity(existing.get());
            }
        }

        ChatMessage saved = chatMessageRepository.saveAndFlush(
                new ChatMessage(room, user, content.trim(), normalizedClientId));
        log.debug("Chat message sent: roomId={}, msgId={}, senderId={}", roomId, saved.getId(), userId);
        return ChatMessageResponse.fromEntity(saved);
    }
}
