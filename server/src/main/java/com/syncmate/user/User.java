package com.syncmate.user;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(nullable = false)
    private String password;

    @Column(length = 60)
    private String displayName;

    @Column(length = 500)
    private String bio;

    @Column(length = 16)
    private String avatarColor = "#22C55E";

    @Column(length = 40)
    private String favoriteActivity = "Бег";

    @Column(name = "weight_kg", nullable = false, columnDefinition = "double precision default 70.0")
    private Double weightKg = 70.0;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public User() {}

    public User(String username, String password) {
        this.username = username;
        this.password = password;
    }

    public User(Long id, String username, String password) {
        this.id = id;
        this.username = username;
        this.password = password;
    }

    @PrePersist
    protected void onCreate() {
        if (avatarColor == null || avatarColor.isBlank()) {
            avatarColor = "#22C55E";
        }
        if (favoriteActivity == null || favoriteActivity.isBlank()) {
            favoriteActivity = "Бег";
        }
        if (weightKg == null || weightKg < 25.0 || weightKg > 250.0) {
            weightKg = 70.0;
        }
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public String getPassword() { return password; }

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }

    public String getBio() { return bio; }
    public void setBio(String bio) { this.bio = bio; }

    public String getAvatarColor() { return avatarColor; }
    public void setAvatarColor(String avatarColor) { this.avatarColor = avatarColor; }

    public String getFavoriteActivity() { return favoriteActivity; }
    public void setFavoriteActivity(String favoriteActivity) { this.favoriteActivity = favoriteActivity; }

    public Double getWeightKg() { return weightKg != null ? weightKg : 70.0; }
    public void setWeightKg(Double weightKg) { this.weightKg = weightKg; }

    public Instant getCreatedAt() { return createdAt; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof User user)) return false;
        return Objects.equals(id, user.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
