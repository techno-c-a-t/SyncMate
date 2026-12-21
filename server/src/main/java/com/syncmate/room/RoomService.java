package com.syncmate.room;

import com.syncmate.room.dto.CreateRoomRequest;
import com.syncmate.room.dto.PublicRoomsPageResponse;
import com.syncmate.room.dto.RoomResponse;
import com.syncmate.room.exception.InvalidRoomStateException;
import com.syncmate.room.exception.RoomAccessDeniedException;
import com.syncmate.room.exception.RoomNotFoundException;
import com.syncmate.room.exception.UserBannedException;
import com.syncmate.telemetry.TelemetryUpdatedEvent;
import com.syncmate.user.User;
import com.syncmate.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Comparator;
import java.util.Optional;

@Service
public class RoomService {

    private static final Logger log = LoggerFactory.getLogger(RoomService.class);
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final RoomRepository roomRepository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher eventPublisher;

    public RoomService(
            RoomRepository roomRepository,
            UserRepository userRepository,
            ApplicationEventPublisher eventPublisher
    ) {
        this.roomRepository = roomRepository;
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public RoomResponse createRoom(CreateRoomRequest request, Long effectiveOwnerId) {
        if (effectiveOwnerId == null) {
            throw new IllegalArgumentException("ID владельца комнаты не указан");
        }

        User owner = userRepository.findById(effectiveOwnerId)
                .orElseThrow(() -> new IllegalArgumentException("Владелец не найден: ID " + effectiveOwnerId));

        if (roomRepository.existsByParticipants_Id(owner.getId())) {
            throw new InvalidRoomStateException("Вы уже состоите в комнате. Сначала выйдите из текущей комнаты.");
        }

        boolean isPublic = Boolean.TRUE.equals(request.isPublic());
        int broadcastInterval = request.broadcastIntervalSec() != null ? request.broadcastIntervalSec() : 2;
        if (!RoomStatusChangedEvent.ALLOWED_BROADCAST_INTERVALS.contains(broadcastInterval)) {
            throw new IllegalArgumentException("Допустимые интервалы рассылки: 1, 2, 5 или 10 секунд");
        }
        String inviteCode = generateUniqueCode(isPublic);

        Room room = new Room(request.title().trim(), inviteCode, owner, request.goal(), isPublic);
        room.setBroadcastIntervalSec(broadcastInterval);
        room.setRoomMode(parseRoomMode(request.roomMode()));
        room.setActivityType(parseActivityType(request.activityType()));
        applyGoalConfig(room, request.goal(), request.goalType(), request.goalValue(), request.goalLat(), request.goalLon());
        Room savedRoom = roomRepository.save(room);
        log.info("Room created: roomId={}, inviteCode={}, isPublic={}, ownerId={}",
                savedRoom.getId(), savedRoom.getInviteCode(), isPublic, effectiveOwnerId);

        return RoomResponse.fromEntity(savedRoom);
    }

    @Transactional(readOnly = true)
    public RoomResponse getRoomByCode(String inviteCode) {
        Room room = roomRepository.findByInviteCode(inviteCode)
                .orElseThrow(() -> new RoomNotFoundException("Комната с кодом " + inviteCode + " не найдена"));

        return RoomResponse.fromEntity(room);
    }

    @Transactional(readOnly = true)
    public Optional<RoomResponse> getMyActiveRoom(Long userId) {
        log.debug("Checking active room for userId={}", userId);
        return roomRepository.findFirstByParticipants_IdOrderByIdDesc(userId)
                .map(RoomResponse::fromEntity);
    }

    @Transactional(readOnly = true)
    public RoomResponse getRoomById(Long roomId) {
        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));

        return RoomResponse.fromEntity(room);
    }

    @Transactional(readOnly = true)
    public RoomResponse getRoomByIdForUser(Long roomId, Long userId) {
        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));
        if (!room.isPublic()) {
            boolean isMember = room.getParticipants().stream().anyMatch(u -> u.getId().equals(userId))
                    || room.getOwner().getId().equals(userId);
            if (!isMember) {
                throw new RoomAccessDeniedException("Нет доступа к приватной комнате");
            }
        }
        return RoomResponse.fromEntity(room);
    }

    @Transactional(readOnly = true)
    public PublicRoomsPageResponse getPublicRoomCodes(int page, int size, String q) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(50, Math.max(1, size));
        String trimmed = (q == null) ? "" : q.trim();
        String query = trimmed.isEmpty() ? "" : trimmed.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        Page<String> result = roomRepository.findPublicRoomCodes(query, PageRequest.of(safePage, safeSize));
        return new PublicRoomsPageResponse(
                result.getContent(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.hasNext()
        );
    }

    @Transactional
    public RoomResponse joinRoom(String inviteCode, Long effectiveUserId) {
        if (effectiveUserId == null) {
            throw new IllegalArgumentException("ID пользователя не указан");
        }

        Room room = roomRepository.findByInviteCode(inviteCode)
                .orElseThrow(() -> new RoomNotFoundException("Комната не найдена: " + inviteCode));

        User user = userRepository.findById(effectiveUserId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден: ID " + effectiveUserId));

        if (room.getParticipants().contains(user)) {
            return RoomResponse.fromEntity(room);
        }

        if (room.isBanned(user)) {
            log.warn("Banned user attempt to join room: roomId={}, userId={}", room.getId(), effectiveUserId);
            throw new UserBannedException("Вы заблокированы в этой комнате");
        }

        if (room.getStatus() == RoomStatus.FINISHED) {
            throw new InvalidRoomStateException("Тренировка в этой комнате уже завершена");
        }

        if (room.isEntryClosed()) {
            throw new InvalidRoomStateException("Вход в комнату закрыт владельцем");
        }

        if (roomRepository.existsByParticipants_Id(user.getId())) {
            throw new InvalidRoomStateException("Вы уже состоите в другой комнате. Сначала выйдите из неё.");
        }

        room.getParticipants().add(user);
        room.getRecentlyLeftUsers().remove(user);
        eventPublisher.publishEvent(new TelemetryUpdatedEvent(room.getId()));
        log.info("User joined room: roomId={}, inviteCode={}, userId={}", room.getId(), inviteCode, effectiveUserId);
        return RoomResponse.fromEntity(room);
    }

    @Transactional
    public RoomResponse leaveRoom(Long roomId, Long effectiveUserId) {
        if (effectiveUserId == null) {
            throw new IllegalArgumentException("ID пользователя не указан");
        }

        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));

        User user = userRepository.findById(effectiveUserId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден: ID " + effectiveUserId));

        return performLeave(room, user);
    }

    @Transactional
    public RoomResponse leaveRoomByCode(String inviteCode, Long effectiveUserId) {
        if (effectiveUserId == null) {
            throw new IllegalArgumentException("ID пользователя не указан");
        }

        Room room = roomRepository.findByInviteCode(inviteCode)
                .orElseThrow(() -> new RoomNotFoundException("Комната с кодом " + inviteCode + " не найдена"));

        User user = userRepository.findById(effectiveUserId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден: ID " + effectiveUserId));

        return performLeave(room, user);
    }

    private RoomResponse performLeave(Room room, User user) {
        boolean wasParticipant = room.getParticipants().remove(user);
        if (wasParticipant) {
            if (room.getOwner().getId().equals(user.getId())) {
                room.getParticipants().stream()
                        .min(Comparator.comparing(User::getId))
                        .ifPresent(newOwner -> {
                            room.setOwner(newOwner);
                            log.info("Auto-transferred ownership of roomId={} to userId={}", room.getId(), newOwner.getId());
                        });
            } else {
                room.getRecentlyLeftUsers().add(user);
            }
        }
        log.info("User left room: roomId={}, userId={}", room.getId(), user.getId());
        if (wasParticipant) {
            eventPublisher.publishEvent(new RoomMemberRemovedEvent(room.getId(), user.getId()));
        }
        return RoomResponse.fromEntity(room);
    }

    @Transactional
    public RoomResponse startWorkout(Long roomId, Long effectiveAdminId) {
        Room room = requireOwner(roomId, effectiveAdminId, "Только владелец комнаты может запустить тренировку");
        if (room.getStatus() != RoomStatus.WAITING) {
            throw new InvalidRoomStateException("Тренировка уже запущена или завершена");
        }
        room.setStatus(RoomStatus.TRAINING);
        room.setStartedAt(Instant.now());
        roomRepository.save(room);
        log.info("Workout started: roomId={}, adminId={}", roomId, effectiveAdminId);
        eventPublisher.publishEvent(new RoomStatusChangedEvent(roomId, RoomStatus.TRAINING));
        return RoomResponse.fromEntity(room);
    }

    @Transactional
    public RoomResponse finishWorkout(Long roomId, Long effectiveAdminId) {
        Room room = requireOwner(roomId, effectiveAdminId, "Только владелец комнаты может завершить тренировку");
        if (room.getStatus() != RoomStatus.TRAINING) {
            throw new InvalidRoomStateException("Завершить можно только активную тренировку");
        }
        room.setStatus(RoomStatus.FINISHED);
        room.setFinishedAt(Instant.now());
        roomRepository.save(room);
        log.info("Workout finished: roomId={}, adminId={}", roomId, effectiveAdminId);
        eventPublisher.publishEvent(new RoomStatusChangedEvent(roomId, RoomStatus.FINISHED));
        return RoomResponse.fromEntity(room);
    }

    @Transactional
    public RoomResponse setBroadcastInterval(Long roomId, Long effectiveAdminId, int intervalSec) {
        Room room = requireOwner(roomId, effectiveAdminId, "Только владелец комнаты может менять интервал рассылки");
        if (!RoomStatusChangedEvent.ALLOWED_BROADCAST_INTERVALS.contains(intervalSec)) {
            throw new IllegalArgumentException("Допустимые интервалы рассылки: 1, 2, 5 или 10 секунд");
        }
        room.setBroadcastIntervalSec(intervalSec);
        log.info("Room broadcastIntervalSec updated: roomId={}, intervalSec={}", roomId, intervalSec);
        return RoomResponse.fromEntity(room);
    }

    @Transactional
    public RoomResponse setGoal(Long roomId, Long effectiveAdminId, String goal) {
        return setGoal(roomId, effectiveAdminId, goal, null, null, null, null);
    }

    @Transactional
    public RoomResponse setGoal(
            Long roomId,
            Long effectiveAdminId,
            String goal,
            String goalTypeStr,
            Double goalValue,
            Double goalLat,
            Double goalLon
    ) {
        Room room = requireOwner(roomId, effectiveAdminId, "Только владелец комнаты может установить цель");
        applyGoalConfig(room, goal, goalTypeStr, goalValue, goalLat, goalLon);
        log.info("Room goal updated: roomId={}, adminId={}, goal={}, goalType={}, goalValue={}",
                roomId, effectiveAdminId, room.getGoal(), room.getGoalType(), room.getGoalValue());
        return RoomResponse.fromEntity(room);
    }

    private static RoomMode parseRoomMode(String raw) {
        if (raw == null || raw.isBlank()) {
            return RoomMode.NORMAL;
        }
        try {
            return RoomMode.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Недопустимый режим комнаты: " + raw + " (ожидается NORMAL или MARATHON)");
        }
    }

    private static ActivityType parseActivityType(String raw) {
        try {
            return ActivityType.parseOrDefault(raw);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Недопустимый тип активности: " + raw + " (ожидается RUNNING, WALKING или CYCLING)");
        }
    }

    private static void applyGoalConfig(
            Room room,
            String goalText,
            String goalTypeStr,
            Double goalValue,
            Double goalLat,
            Double goalLon
    ) {
        room.setGoal(goalText);
        if (goalTypeStr == null || goalTypeStr.isBlank()) {
            if (goalValue != null && (!Double.isFinite(goalValue) || goalValue < 0.0)) {
                throw new IllegalArgumentException("goalValue не может быть отрицательным");
            }
            if (goalValue == null && goalLat == null && goalLon == null) {
                return;
            }
            room.setGoalType(GoalType.NONE);
            room.setGoalValue(null);
            room.setGoalLat(null);
            room.setGoalLon(null);
            return;
        }
        GoalType gt;
        try {
            gt = GoalType.valueOf(goalTypeStr.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Недопустимый тип цели: " + goalTypeStr);
        }
        if (gt == GoalType.NONE) {
            room.setGoalType(GoalType.NONE);
            room.setGoalValue(null);
            room.setGoalLat(null);
            room.setGoalLon(null);
            return;
        }
        if (gt == GoalType.DISTANCE_METERS || gt == GoalType.DURATION_SEC || gt == GoalType.CALORIES) {
            if (goalValue == null || !Double.isFinite(goalValue) || goalValue <= 0.0) {
                throw new IllegalArgumentException("Для цели " + gt + " требуется положительное goalValue");
            }
        } else if (gt == GoalType.GEO_POINT) {
            if (goalLat == null || goalLon == null
                    || !Double.isFinite(goalLat) || !Double.isFinite(goalLon)
                    || goalLat < -90.0 || goalLat > 90.0
                    || goalLon < -180.0 || goalLon > 180.0) {
                throw new IllegalArgumentException("Для цели GEO_POINT требуются корректные goalLat и goalLon");
            }
        }
        room.setGoalType(gt);
        room.setGoalValue(goalValue);
        room.setGoalLat(goalLat);
        room.setGoalLon(goalLon);
    }

    @Transactional
    public RoomResponse kickUser(Long roomId, Long effectiveAdminId, Long targetUserId) {
        Room room = requireOwner(roomId, effectiveAdminId, "Только владелец комнаты может исключать участников");
        if (room.getOwner().getId().equals(targetUserId)) {
            throw new IllegalArgumentException("Владелец не может исключить самого себя");
        }
        User targetUser = userRepository.findById(targetUserId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден: ID " + targetUserId));

        if (room.getParticipants().remove(targetUser)) {
            room.getRecentlyLeftUsers().add(targetUser);
        }
        eventPublisher.publishEvent(new RoomMemberRemovedEvent(roomId, targetUserId));
        log.info("User kicked from room: roomId={}, adminId={}, targetUserId={}", roomId, effectiveAdminId, targetUserId);
        return RoomResponse.fromEntity(room);
    }

    @Transactional
    public RoomResponse banUser(Long roomId, Long effectiveAdminId, Long targetUserId) {
        Room room = requireOwner(roomId, effectiveAdminId, "Только владелец комнаты может блокировать участников");
        if (room.getOwner().getId().equals(targetUserId)) {
            throw new IllegalArgumentException("Владелец не может заблокировать самого себя");
        }
        User targetUser = userRepository.findById(targetUserId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден: ID " + targetUserId));

        room.getParticipants().remove(targetUser);
        room.getRecentlyLeftUsers().remove(targetUser);
        room.getBannedUsers().add(targetUser);
        eventPublisher.publishEvent(new RoomMemberRemovedEvent(roomId, targetUserId));
        log.info("User banned from room: roomId={}, adminId={}, targetUserId={}", roomId, effectiveAdminId, targetUserId);

        return RoomResponse.fromEntity(room);
    }

    @Transactional
    public RoomResponse unbanUser(Long roomId, Long effectiveAdminId, Long targetUserId) {
        Room room = requireOwner(roomId, effectiveAdminId, "Только владелец комнаты может разблокировать участников");
        User targetUser = userRepository.findById(targetUserId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден: ID " + targetUserId));

        room.getBannedUsers().remove(targetUser);
        log.info("User unbanned from room: roomId={}, adminId={}, targetUserId={}", roomId, effectiveAdminId, targetUserId);
        return RoomResponse.fromEntity(room);
    }

    @Transactional
    public RoomResponse transferOwner(Long roomId, Long effectiveAdminId, Long newOwnerId) {
        Room room = requireOwner(roomId, effectiveAdminId, "Только владелец комнаты может передать права");
        if (room.getOwner().getId().equals(newOwnerId)) {
            return RoomResponse.fromEntity(room);
        }
        User newOwner = userRepository.findById(newOwnerId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден: ID " + newOwnerId));
        if (!room.getParticipants().contains(newOwner)) {
            throw new IllegalArgumentException("Новый владелец должен быть участником комнаты");
        }
        room.setOwner(newOwner);
        log.info("Ownership transferred: roomId={}, from={}, to={}", roomId, effectiveAdminId, newOwnerId);
        return RoomResponse.fromEntity(room);
    }

    @Transactional
    public RoomResponse setEntryClosed(Long roomId, Long effectiveAdminId, boolean entryClosed) {
        Room room = requireOwner(roomId, effectiveAdminId, "Только владелец комнаты может управлять входом");
        room.setEntryClosed(entryClosed);
        log.info("Room entryClosed updated: roomId={}, entryClosed={}", roomId, entryClosed);
        return RoomResponse.fromEntity(room);
    }

    private Room requireOwner(Long roomId, Long effectiveAdminId, String message) {
        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));
        if (!room.getOwner().getId().equals(effectiveAdminId)) {
            log.warn("Unauthorized room admin action: roomId={}, actorId={}, ownerId={}",
                    roomId, effectiveAdminId, room.getOwner().getId());
            throw new RoomAccessDeniedException(message);
        }
        return room;
    }

    private String generateUniqueCode(boolean isPublic) {
        String prefix = isPublic ? "PUB-" : "PRV-";
        int len = isPublic ? 6 : 8;
        String code;
        do {
            StringBuilder sb = new StringBuilder(prefix);
            for (int i = 0; i < len; i++) {
                sb.append(CODE_ALPHABET.charAt(SECURE_RANDOM.nextInt(CODE_ALPHABET.length())));
            }
            code = sb.toString();
        } while (roomRepository.existsByInviteCode(code));
        return code;
    }
}
