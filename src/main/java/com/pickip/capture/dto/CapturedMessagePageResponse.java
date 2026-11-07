package com.pickip.capture.dto;

import java.util.List;

public record CapturedMessagePageResponse(List<CapturedMessageResponse> items, String nextCursor) {}
