package com.syncmate.user;

import com.syncmate.user.dto.UpdateProfileRequest;
import com.syncmate.user.dto.UserProfileResponse;
import com.syncmate.user.dto.UserSummaryResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;

    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getProfile(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден: ID " + userId));
        return UserProfileResponse.fromEntity(user);
    }

    @Transactional
    public UserProfileResponse updateProfile(Long userId, UpdateProfileRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден: ID " + userId));

        if (request.displayName() != null) {
            String trimmed = request.displayName().trim();
            user.setDisplayName(trimmed.isEmpty() ? null : trimmed);
        }
        if (request.bio() != null) {
            String trimmed = request.bio().trim();
            user.setBio(trimmed.isEmpty() ? null : trimmed);
        }
        if (request.avatarColor() != null && !request.avatarColor().isBlank()) {
            user.setAvatarColor(request.avatarColor().toUpperCase());
        }
        if (request.favoriteActivity() != null && !request.favoriteActivity().isBlank()) {
            user.setFavoriteActivity(request.favoriteActivity().trim());
        }
        if (request.weightKg() != null) {
            user.setWeightKg(request.weightKg());
        }

        User saved = userRepository.save(user);
        log.info("Updated profile for userId={}", userId);
        return UserProfileResponse.fromEntity(saved);
    }

    @Transactional(readOnly = true)
    public List<UserSummaryResponse> searchUsers(Long currentUserId, String query) {
        PageRequest limit = PageRequest.of(0, 20);
        List<User> found;
        if (query == null || query.isBlank()) {
            found = userRepository.findOtherUsers(currentUserId, limit);
        } else {
            String escaped = escapeLike(query.trim());
            found = userRepository.searchUsers(escaped, currentUserId, limit);
        }
        return found.stream().map(UserSummaryResponse::fromEntity).toList();
    }

    private static String escapeLike(String input) {
        return input.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
