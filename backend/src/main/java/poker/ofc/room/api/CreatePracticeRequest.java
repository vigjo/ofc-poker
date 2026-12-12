package poker.ofc.room.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreatePracticeRequest(@NotBlank @Size(max = 24) String displayName, Boolean solverFeedback) {}
