package com.pickip.platform.oauth;

import com.pickip.platform.domain.ConnectedWorkspace;
import com.pickip.platform.domain.PlatformProvider;
import java.net.URI;

public interface PlatformOAuthClient {
    PlatformProvider provider();
    URI buildAuthorizationUri(String state);
    ConnectedWorkspace exchange(String code);
}
