package com.example.btp.scaffold.business.model;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TriggerDocumentRequest(
        @NotBlank @Size(max = 128) String sourceDocumentId,
        @Size(max = 255) String fileName,
        @Email @Size(max = 320) String notifyEmail) {
}
