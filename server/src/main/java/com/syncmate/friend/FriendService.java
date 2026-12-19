package com.syncmate.friend;

import com.syncmate.friend.dto.FriendDto;
import com.syncmate.friend.dto.FriendRequestDto;
import com.syncmate.friend.dto.FriendRequestsResponse;
import com.syncmate.user.User;
import com.syncmate.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
public class FriendService {

    private static final Logger log = LoggerFactory.getLogger(FriendService.class);

    private final FriendshipRepository friendshipRepository;
    private final UserRepository userRepository;

    public FriendService(FriendshipRepository friendshipRepository, UserRepository userRepository) {
        this.friendshipRepository = friendshipRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public List<FriendDto> getFriends(Long userId) {
        return friendshipRepository.findAcceptedForUser(userId).stream()
                .map(f -> {
                    User other = f.getRequester().getId().equals(userId) ? f.getAddressee() : f.getRequester();
                    return toFriendDto(other, f.getUpdatedAt());
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public FriendRequestsResponse getFriendRequests(Long userId) {
        List<FriendRequestDto> incoming = friendshipRepository
                .findByAddressee_IdAndStatusOrderByCreatedAtDesc(userId, FriendshipStatus.PENDING)
                .stream()
                .map(f -> toRequestDto(f, f.getRequester()))
                .toList();

        List<FriendRequestDto> outgoing = friendshipRepository
                .findByRequester_IdAndStatusOrderByCreatedAtDesc(userId, FriendshipStatus.PENDING)
                .stream()
                .map(f -> toRequestDto(f, f.getAddressee()))
                .toList();

        return new FriendRequestsResponse(incoming, outgoing);
    }

    @Transactional
    public FriendRequestDto sendRequest(Long currentUserId, String targetUsername) {
        User requester = userRepository.findById(currentUserId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        User addressee = userRepository.findByUsername(targetUsername)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь " + targetUsername + " не найден"));

        if (requester.getId().equals(addressee.getId())) {
            throw new IllegalArgumentException("Нельзя добавить в друзья самого себя");
        }

        Optional<Friendship> existingOpt = friendshipRepository.findBetweenUsers(requester.getId(), addressee.getId());
        if (existingOpt.isPresent()) {
            Friendship existing = existingOpt.get();
            if (existing.getStatus() == FriendshipStatus.ACCEPTED) {
                throw new IllegalStateException("Вы уже в друзьях с пользователем " + addressee.getUsername());
            }
            if (existing.getStatus() == FriendshipStatus.PENDING) {
                if (existing.getRequester().getId().equals(requester.getId())) {
                    throw new IllegalStateException("Заявка в друзья уже отправлена");
                }
                // Встречная заявка -> автоматически принимаем
                existing.setStatus(FriendshipStatus.ACCEPTED);
                Friendship saved = friendshipRepository.save(existing);
                log.info("Auto-accepted reverse friend request: id={}, users=({}, {})",
                        saved.getId(), requester.getId(), addressee.getId());
                return toRequestDto(saved, addressee);
            }
            // Previously DECLINED -> reuse row
            existing.setRequester(requester);
            existing.setAddressee(addressee);
            existing.setStatus(FriendshipStatus.PENDING);
            Friendship saved = friendshipRepository.save(existing);
            log.info("Re-sent friend request: id={}, from={}, to={}", saved.getId(), requester.getId(), addressee.getId());
            return toRequestDto(saved, addressee);
        }

        Friendship created = friendshipRepository.save(new Friendship(requester, addressee, FriendshipStatus.PENDING));
        log.info("Friend request sent: id={}, from={}, to={}", created.getId(), requester.getId(), addressee.getId());
        return toRequestDto(created, addressee);
    }

    @Transactional
    public FriendDto acceptRequest(Long currentUserId, Long requestId) {
        Friendship friendship = friendshipRepository.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Заявка не найдена"));

        if (!friendship.getAddressee().getId().equals(currentUserId)) {
            throw new IllegalArgumentException("Принять заявку может только получатель");
        }
        if (friendship.getStatus() != FriendshipStatus.PENDING) {
            throw new IllegalStateException("Заявка уже обработана");
        }

        friendship.setStatus(FriendshipStatus.ACCEPTED);
        Friendship saved = friendshipRepository.save(friendship);
        log.info("Friend request accepted: id={}, by={}", requestId, currentUserId);
        return toFriendDto(saved.getRequester(), saved.getUpdatedAt());
    }

    @Transactional
    public void declineOrCancelRequest(Long currentUserId, Long requestId) {
        Friendship friendship = friendshipRepository.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Заявка не найдена"));

        boolean isParticipant = friendship.getAddressee().getId().equals(currentUserId)
                || friendship.getRequester().getId().equals(currentUserId);
        if (!isParticipant) {
            throw new IllegalArgumentException("Нет доступа к этой заявке");
        }
        if (friendship.getStatus() != FriendshipStatus.PENDING) {
            throw new IllegalStateException("Заявка уже обработана");
        }

        friendship.setStatus(FriendshipStatus.DECLINED);
        friendshipRepository.save(friendship);
        log.info("Friend request declined/cancelled: id={}, by={}", requestId, currentUserId);
    }

    @Transactional
    public void removeFriend(Long currentUserId, Long friendUserId) {
        Friendship friendship = friendshipRepository.findBetweenUsers(currentUserId, friendUserId)
                .orElseThrow(() -> new IllegalArgumentException("Дружба не найдена"));
        friendshipRepository.delete(friendship);
        log.info("Friend removed: userId={}, friendUserId={}", currentUserId, friendUserId);
    }

    @Transactional(readOnly = true)
    public boolean areFriends(Long userA, Long userB) {
        if (userA == null || userB == null) {
            return false;
        }
        return friendshipRepository.existsAcceptedFriendship(userA, userB);
    }

    private static FriendDto toFriendDto(User user, java.time.Instant since) {
        return new FriendDto(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getAvatarColor() != null ? user.getAvatarColor() : "#22C55E",
                since
        );
    }

    private static FriendRequestDto toRequestDto(Friendship f, User otherUser) {
        return new FriendRequestDto(
                f.getId(),
                otherUser.getId(),
                otherUser.getUsername(),
                otherUser.getDisplayName(),
                otherUser.getAvatarColor() != null ? otherUser.getAvatarColor() : "#22C55E",
                f.getStatus().name(),
                f.getCreatedAt()
        );
    }
}
