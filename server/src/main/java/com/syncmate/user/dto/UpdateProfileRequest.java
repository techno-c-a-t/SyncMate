package com.syncmate.user.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateProfileRequest(
        @Size(max = 60, message = "Отображаемое имя не должно превышать 60 символов")
        String displayName,

        @Size(max = 500, message = "Описание не должно превышать 500 символов")
        String bio,

        @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "Цвет аватара должен быть в формате #RRGGBB")
        String avatarColor,

        @Size(max = 40, message = "Любимая активность не должна превышать 40 символов")
        String favoriteActivity,

        @DecimalMin(value = "25.0", message = "Вес должен быть не менее 25 кг")
        @DecimalMax(value = "250.0", message = "Вес должен быть не более 250 кг")
        Double weightKg
) {}
