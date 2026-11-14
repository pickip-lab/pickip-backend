package com.pickip.capture.dto;

import com.pickip.reaction.domain.ReactionCategory;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record UpdateMessageCategoriesRequest(
        @NotNull @Size(max = 4) List<@NotNull ReactionCategory> categories) {}
