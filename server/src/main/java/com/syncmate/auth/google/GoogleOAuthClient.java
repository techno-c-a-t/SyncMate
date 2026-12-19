package com.syncmate.auth.google;

public interface GoogleOAuthClient {
    boolean isConfigured();
    boolean isWebCodeFlowEnabled();
    boolean isDesktopCodeFlowEnabled();
    String getPrimaryClientId();
    String getClientIdForPlatform(String platform);
    GoogleUserInfo exchangeCodeAndVerify(String code, String redirectUri, String platform);
    GoogleUserInfo verifyIdToken(String idToken);
}
