package com.syncmate.room;

import com.syncmate.user.User;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

@Entity
@Table(name = "rooms")
public class Room {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, unique = true)
    private String inviteCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RoomStatus status;

    @Column
    private String goal;

    @Enumerated(EnumType.STRING)
    @Column(name = "room_mode", nullable = false, columnDefinition = "varchar(32) default 'NORMAL'")
    private RoomMode roomMode = RoomMode.NORMAL;

    @Enumerated(EnumType.STRING)
    @Column(name = "activity_type", nullable = false, columnDefinition = "varchar(32) default 'RUNNING'")
    private ActivityType activityType = ActivityType.RUNNING;

    @Enumerated(EnumType.STRING)
    @Column(name = "goal_type", nullable = false, columnDefinition = "varchar(32) default 'NONE'")
    private GoalType goalType = GoalType.NONE;

    @Column(name = "goal_value")
    private Double goalValue;

    @Column(name = "goal_lat")
    private Double goalLat;

    @Column(name = "goal_lon")
    private Double goalLon;

    @Column(name = "is_public", nullable = false)
    private boolean isPublic = false;

    @Column(name = "entry_closed", nullable = false)
    private boolean entryClosed = false;

    @Column(name = "broadcast_interval_sec", nullable = false, columnDefinition = "integer default 2")
    private int broadcastIntervalSec = 2;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @ManyToOne(optional = false)
    @JoinColumn(name = "owner_id")
    private User owner;

    @ManyToMany
    @JoinTable(
        name = "room_participants",
        joinColumns = @JoinColumn(name = "room_id"),
        inverseJoinColumns = @JoinColumn(name = "user_id")
    )
    private Set<User> participants = new HashSet<>();

    @ManyToMany
    @JoinTable(
        name = "room_banned_users",
        joinColumns = @JoinColumn(name = "room_id"),
        inverseJoinColumns = @JoinColumn(name = "user_id")
    )
    private Set<User> bannedUsers = new HashSet<>();

    @ManyToMany
    @JoinTable(
        name = "room_recently_left",
        joinColumns = @JoinColumn(name = "room_id"),
        inverseJoinColumns = @JoinColumn(name = "user_id")
    )
    private Set<User> recentlyLeftUsers = new HashSet<>();

    public Room() {}

    public Room(String title, String inviteCode, User owner) {
        this(title, inviteCode, owner, null, false);
    }

    public Room(String title, String inviteCode, User owner, String goal) {
        this(title, inviteCode, owner, goal, false);
    }

    public Room(String title, String inviteCode, User owner, String goal, boolean isPublic) {
        this.title = title;
        this.inviteCode = inviteCode;
        this.owner = owner;
        this.goal = goal;
        this.isPublic = isPublic;
        this.entryClosed = false;
        this.createdAt = Instant.now();
        this.status = RoomStatus.WAITING;
        this.participants.add(owner);
    }

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public String getInviteCode() { return inviteCode; }
    public RoomStatus getStatus() { return status; }
    public void setStatus(RoomStatus status) { this.status = status; }
    public String getGoal() { return goal; }
    public void setGoal(String goal) { this.goal = goal; }
    public RoomMode getRoomMode() { return roomMode != null ? roomMode : RoomMode.NORMAL; }
    public void setRoomMode(RoomMode roomMode) { this.roomMode = roomMode != null ? roomMode : RoomMode.NORMAL; }
    public ActivityType getActivityType() { return activityType != null ? activityType : ActivityType.RUNNING; }
    public void setActivityType(ActivityType activityType) { this.activityType = activityType != null ? activityType : ActivityType.RUNNING; }
    public GoalType getGoalType() { return goalType != null ? goalType : GoalType.NONE; }
    public void setGoalType(GoalType goalType) { this.goalType = goalType != null ? goalType : GoalType.NONE; }
    public Double getGoalValue() { return goalValue; }
    public void setGoalValue(Double goalValue) { this.goalValue = goalValue; }
    public Double getGoalLat() { return goalLat; }
    public void setGoalLat(Double goalLat) { this.goalLat = goalLat; }
    public Double getGoalLon() { return goalLon; }
    public void setGoalLon(Double goalLon) { this.goalLon = goalLon; }
    public boolean isPublic() { return isPublic; }
    public void setPublic(boolean aPublic) { isPublic = aPublic; }
    public boolean isEntryClosed() { return entryClosed; }
    public void setEntryClosed(boolean entryClosed) { this.entryClosed = entryClosed; }
    public int getBroadcastIntervalSec() { return broadcastIntervalSec; }
    public void setBroadcastIntervalSec(int broadcastIntervalSec) { this.broadcastIntervalSec = broadcastIntervalSec; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant finishedAt) { this.finishedAt = finishedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public User getOwner() { return owner; }
    public void setOwner(User owner) { this.owner = owner; }
    public Set<User> getParticipants() { return participants; }
    public Set<User> getBannedUsers() { return bannedUsers; }
    public Set<User> getRecentlyLeftUsers() { return recentlyLeftUsers; }

    public boolean isBanned(User user) {
        return bannedUsers.contains(user);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Room room)) return false;
        return Objects.equals(id, room.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
