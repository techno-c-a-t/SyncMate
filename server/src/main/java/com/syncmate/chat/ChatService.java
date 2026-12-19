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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ChatMessageRepository chatMessageRepository;
    private final RoomRepository roomRepository;
    private final UserRepository userRepository;

    public ChatService(
            ChatMessageRepository chatMessageRepository,
            RoomRepository roomRepository,
            UserRepository userRepository
    ) {
        this.chatMessageRepository = chatMessageRepository;
        this.roomRepository = roomRepository;
        this.userRepository = userRepository;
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

    @Transactional
    public ChatMessageResponse sendMessage(Long roomId, Long userId, String content) {
        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        if (!room.getParticipants().contains(user)) {
            throw new RoomAccessDeniedException("Отправлять сообщения могут только участники комнаты");
        }

        ChatMessage saved = chatMessageRepository.save(new ChatMessage(room, user, content.trim()));
        log.debug("Chat message sent: roomId={}, msgId={}, senderId={}", roomId, saved.getId(), userId);
        return ChatMessageResponse.fromEntity(saved);
    }
}
