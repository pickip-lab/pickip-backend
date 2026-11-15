package com.pickip.capture.service;

import com.pickip.auth.service.AuthService;
import com.pickip.capture.domain.CapturedMessage;
import com.pickip.capture.dto.CapturedMessagePageResponse;
import com.pickip.capture.dto.CapturedMessageResponse;
import com.pickip.capture.repository.CapturedMessageQueryRepository;
import com.pickip.common.exception.ApiException;
import com.pickip.platform.domain.PlatformProvider;
import com.pickip.reaction.domain.ReactionCategory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
public class CapturedMessageQueryService {
    private final AuthService auth;
    private final CapturedMessageQueryRepository repository;

    public CapturedMessageQueryService(AuthService auth, CapturedMessageQueryRepository repository) {
        this.auth = auth;
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public CapturedMessagePageResponse list(Long userId, String categoryValue, String providerValue,
                                            String cursorValue, int size) {
        auth.getUser(userId);
        if (size < 1 || size > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAGE_SIZE", "조회 개수는 1부터 100까지 가능합니다.");
        }
        ReactionCategory category = parseCategory(categoryValue);
        PlatformProvider provider = parseProvider(providerValue);
        MessageCursorCodec.Cursor cursor = MessageCursorCodec.decode(cursorValue, userId, category, provider);
        List<CapturedMessage> found = repository.list(userId, category, provider,
                cursor == null ? null : cursor.capturedAt(), cursor == null ? null : cursor.id(), size + 1);
        boolean hasMore = found.size() > size;
        List<CapturedMessage> page = hasMore ? found.subList(0, size) : found;
        return new CapturedMessagePageResponse(page.stream().map(CapturedMessageResponse::from).toList(),
                hasMore ? MessageCursorCodec.encode(page.getLast(), userId, category, provider) : null);
    }

    @Transactional(readOnly = true)
    public CapturedMessageResponse detail(Long userId, Long id) {
        auth.getUser(userId);
        return repository.findByIdAndUserId(id, userId)
                .map(CapturedMessageResponse::from)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MESSAGE_NOT_FOUND",
                        "메시지를 찾을 수 없습니다."));
    }

    private ReactionCategory parseCategory(String value) {
        if (value == null) return null;
        try {
            return ReactionCategory.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CATEGORY", "지원하지 않는 카테고리입니다.");
        }
    }

    private PlatformProvider parseProvider(String value) {
        if (value == null) return null;
        try {
            return PlatformProvider.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PROVIDER", "지원하지 않는 플랫폼입니다.");
        }
    }
}
