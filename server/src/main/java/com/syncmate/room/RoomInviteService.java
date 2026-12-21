package com.syncmate.room;

import com.syncmate.friend.FriendService;
import com.syncmate.room.dto.RoomInviteResponse;
import com.syncmate.room.dto.RoomResponse;
import com.syncmate.room.exception.InvalidRoomStateException;
import com.syncmate.room.exception.RoomAccessDeniedException;
import com.syncmate.room.exception.RoomNotFoundException;
import com.syncmate.user.User;
import com.syncmate.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class RoomInviteService {

    private static final Logger log = LoggerFactory.getLogger(RoomInviteService.class);

    private final RoomInviteRepository roomInviteRepository;
    private final RoomRepository roomRepository;
    private final UserRepository userRepository;
    private final FriendService friendService;
    private final RoomService roomService;

    public RoomInviteService(
            RoomInviteRepository roomInviteRepository,
            RoomRepository roomRepository,
            UserRepository userRepository,
            FriendService friendService,
            RoomService roomService
    ) {
        this.roomInviteRepository = roomInviteRepository;
        this.roomRepository = roomRepository;
        this.userRepository = userRepository;
        this.friendService = friendService;
        this.roomService = roomService;
    }

    @Transactional
    public RoomInviteResponse sendInvite(Long roomId, Long senderId, Long friendUserId) {
        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));

        User sender = userRepository.findById(senderId)
                .orElseThrow(() -> new IllegalArgumentException("Отправитель не найден"));
        User recipient = userRepository.findById(friendUserId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        if (!room.getParticipants().contains(sender)) {
            throw new RoomAccessDeniedException("Приглашать в комнату могут только её участники");
        }
        if (!friendService.areFriends(senderId, friendUserId)) {
            throw new RoomAccessDeniedException("Приглашения можно отправлять только друзьям");
        }
        if (room.getStatus() == RoomStatus.FINISHED) {
            throw new InvalidRoomStateException("Тренировка в этой комнате уже завершена");
        }
        if (room.isEntryClosed()) {
            throw new InvalidRoomStateException("Вход в комнату закрыт владельцем");
        }
        if (room.isBanned(recipient)) {
            throw new RoomAccessDeniedException("Этот пользователь заблокирован в комнате");
        }
        if (room.getParticipants().contains(recipient)) {
            throw new InvalidRoomStateException("Друг уже находится в этой комнате");
        }
        if (roomInviteRepository.existsByRoom_IdAndRecipient_IdAndStatus(roomId, friendUserId, InviteStatus.PENDING)) {
            throw new InvalidRoomStateException("Приглашение этому другу уже отправлено");
        }

        RoomInvite saved = roomInviteRepository.save(new RoomInvite(room, sender, recipient));
        log.info("Room invite sent: inviteId={}, roomId={}, from={}, to={}", saved.getId(), roomId, senderId, friendUserId);
        return RoomInviteResponse.fromEntity(saved);
    }

    @Transactional(readOnly = true)
    public List<RoomInviteResponse> getIncomingInvites(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        return roomInviteRepository.findByRecipient_IdAndStatusOrderByCreatedAtDesc(userId, InviteStatus.PENDING)
                .stream()
                .filter(inv -> inv.getRoom().getStatus() != RoomStatus.FINISHED
                        && !inv.getRoom().isEntryClosed()
                        && !inv.getRoom().isBanned(user))
                .map(RoomInviteResponse::fromEntity)
                .toList();
    }

    @Transactional
    public RoomResponse acceptInvite(Long inviteId, Long userId) {
        RoomInvite invite = roomInviteRepository.findById(inviteId)
                .orElseThrow(() -> new IllegalArgumentException("Приглашение не найдено"));

        if (!invite.getRecipient().getId().equals(userId)) {
            throw new RoomAccessDeniedException("Принять приглашение может только получатель");
        }
        if (invite.getStatus() != InviteStatus.PENDING) {
            throw new InvalidRoomStateException("Приглашение уже обработано");
        }

        RoomResponse joined = roomService.joinRoom(invite.getRoom().getInviteCode(), userId);
        invite.setStatus(InviteStatus.ACCEPTED);
        roomInviteRepository.save(invite);
        log.info("Room invite accepted: inviteId={}, userId={}, roomId={}", inviteId, userId, joined.id());
        return joined;
    }

    @Transactional
    public void declineInvite(Long inviteId, Long userId) {
        RoomInvite invite = roomInviteRepository.findById(inviteId)
                .orElseThrow(() -> new IllegalArgumentException("Приглашение не найдено"));

        if (!invite.getRecipient().getId().equals(userId)) {
            throw new RoomAccessDeniedException("Отклонить приглашение может только получатель");
        }
        if (invite.getStatus() != InviteStatus.PENDING) {
            throw new InvalidRoomStateException("Приглашение уже обработано");
        }

        invite.setStatus(InviteStatus.DECLINED);
        roomInviteRepository.save(invite);
        log.info("Room invite declined: inviteId={}, userId={}", inviteId, userId);
    }
}
