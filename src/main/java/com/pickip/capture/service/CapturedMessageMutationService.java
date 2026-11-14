package com.pickip.capture.service;

import com.pickip.auth.service.AuthService;
import com.pickip.capture.dto.CapturedMessageResponse;
import com.pickip.capture.repository.CapturedMessageMutationRepository;
import com.pickip.capture.repository.CapturedMessageMutationRepository.MessageSourceKey;
import com.pickip.capture.repository.CapturedMessageQueryRepository;
import com.pickip.common.exception.ApiException;
import com.pickip.reaction.domain.ReactionCategory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.EnumSet;
import java.util.List;

@Service
public class CapturedMessageMutationService {
    private final AuthService auth;
    private final CapturedMessageMutationRepository mutations;
    private final CapturedMessageQueryRepository queries;
    private final Clock clock;

    public CapturedMessageMutationService(AuthService auth, CapturedMessageMutationRepository mutations,
                                          CapturedMessageQueryRepository queries, Clock clock) {
        this.auth = auth;
        this.mutations = mutations;
        this.queries = queries;
        this.clock = clock;
    }

    @Transactional
    public CapturedMessageResponse replaceCategories(Long userId, Long messageId,
                                                     List<ReactionCategory> categories) {
        validateCategories(categories);
        MessageSourceKey key = ownedMessage(userId, messageId);
        mutations.replaceCategories(key.id(), categories, clock.instant());
        return response(userId, key.id());
    }

    @Transactional
    public CapturedMessageResponse resetCategories(Long userId, Long messageId) {
        MessageSourceKey key = ownedMessage(userId, messageId);
        mutations.resetCategories(key.id());
        return response(userId, key.id());
    }

    @Transactional
    public void delete(Long userId, Long messageId) {
        MessageSourceKey key = ownedMessage(userId, messageId);
        mutations.delete(userId, key, clock.instant());
    }

    private MessageSourceKey ownedMessage(Long userId, Long messageId) {
        auth.getUser(userId);
        if (!mutations.lockActiveUser(userId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "USER_NOT_ACTIVE", "사용할 수 없는 계정입니다.");
        }
        return mutations.lockOwnedMessage(userId, messageId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MESSAGE_NOT_FOUND",
                        "메시지를 찾을 수 없습니다."));
    }

    private CapturedMessageResponse response(Long userId, Long messageId) {
        return queries.findByIdAndUserId(messageId, userId)
                .map(CapturedMessageResponse::from)
                .orElseThrow(() -> new IllegalStateException("수정한 메시지를 찾을 수 없습니다."));
    }

    private void validateCategories(List<ReactionCategory> categories) {
        if (categories == null || categories.size() > ReactionCategory.values().length) {
            throw invalidCategories();
        }
        EnumSet<ReactionCategory> seen = EnumSet.noneOf(ReactionCategory.class);
        for (ReactionCategory category : categories) {
            if (category == null || !seen.add(category)) throw invalidCategories();
        }
    }

    private ApiException invalidCategories() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CATEGORIES", "카테고리 목록이 올바르지 않습니다.");
    }
}
