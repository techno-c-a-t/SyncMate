package com.syncmate.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SendMessageRequest(
        @NotBlank(message = "Сообщение не может быть пустым")
        @Size(max = 1000, message = "Сообщение не должно превышать 1000 символов")
        String content
) {}
