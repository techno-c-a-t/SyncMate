package com.syncmate.auth.google;

public interface GoogleOAuthClient {
    boolean isConfigured();
    boolean isWebCodeFlowEnabled();
    String getPrimaryClientId();
    GoogleUserInfo exchangeCodeAndVerify(String code, String redirectUri);
    GoogleUserInfo verifyIdToken(String idToken);
}
