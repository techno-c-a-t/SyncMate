package com.syncmate.chat;

import com.syncmate.room.Room;
import com.syncmate.user.User;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.Objects;

@Entity
@Table(
        name = "chat_messages",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_chat_room_sender_client_msg",
                columnNames = {"room_id", "sender_id", "client_message_id"}
        )
)
public class ChatMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "room_id", nullable = false)
    private Room room;

    @ManyToOne(optional = false)
    @JoinColumn(name = "sender_id", nullable = false)
    private User sender;

    @Column(nullable = false, length = 1000)
    private String content;

    @Column(name = "client_message_id", length = 64)
    private String clientMessageId;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public ChatMessage() {}

    public ChatMessage(Room room, User sender, String content) {
        this(room, sender, content, null);
    }

    public ChatMessage(Room room, User sender, String content, String clientMessageId) {
        this.room = room;
        this.sender = sender;
        this.content = content;
        this.clientMessageId = clientMessageId;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Room getRoom() { return room; }
    public User getSender() { return sender; }
    public String getContent() { return content; }
    public String getClientMessageId() { return clientMessageId; }
    public Instant getCreatedAt() { return createdAt; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ChatMessage that)) return false;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
