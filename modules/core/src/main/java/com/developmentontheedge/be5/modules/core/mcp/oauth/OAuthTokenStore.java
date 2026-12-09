package com.developmentontheedge.be5.modules.core.mcp.oauth;

import com.developmentontheedge.be5.database.DbService;

import javax.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** MCP OAuth state. Pending consents and authorization codes live only for the current process. */
public class OAuthTokenStore
{
    public static final long ACCESS_TOKEN_TTL_MS = 60L * 60L * 1000L;
    public static final long REFRESH_TOKEN_TTL_MS = 7L * 24L * 60L * 60L * 1000L;
    public static final long AUTH_CODE_TTL_MS = 10L * 60L * 1000L;
    public static final long CONSENT_TTL_MS = 10L * 60L * 1000L;
    public static final long CLIENT_TTL_MS = 30L * 24L * 60L * 60L * 1000L;

    /** Registration is open to anyone, so the number of remembered clients is bounded. */
    static final int MAX_CLIENTS = 1000;

    public static final String TOKEN_PREFIX = "mcp_at_";
    public static final String REFRESH_PREFIX = "mcp_rt_";
    public static final String CODE_PREFIX = "mcp_ac_";
    public static final String CONSENT_PREFIX = "mcp_cs_";
    public static final String CLIENT_PREFIX = "mcp_cl_";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final Map<String, Consent> consents = new ConcurrentHashMap<>();
    private final Map<String, AuthCode> codes = new ConcurrentHashMap<>();
    private final OAuthRepository repository;

    @Inject
    public OAuthTokenStore(DbService db)
    {
        repository = new OAuthRepository(db);
    }

    abstract static class Expiring
    {
        public final String value;
        public final long expiresAt;

        Expiring(String value, long expiresAt)
        {
            this.value = value;
            this.expiresAt = expiresAt;
        }

        boolean expired()
        {
            return System.currentTimeMillis() > expiresAt;
        }
    }

    /** A client registered dynamically (RFC 7591) with the exact redirect URIs it may use. */
    public static final class RegisteredClient extends Expiring
    {
        public final List<String> redirectUris;
        public final String clientName;

        RegisteredClient(String clientId, List<String> redirectUris, String clientName, long expiresAt)
        {
            super(clientId, expiresAt);
            this.redirectUris = redirectUris;
            this.clientName = clientName;
        }
    }

    /**
     * Ties a consent page submission to the page this server rendered for a signed-in user:
     * the approval cannot be forged by a cross-site request nor replayed for another request.
     */
    public static final class Consent extends Expiring
    {
        private final String sessionId;
        private final String userName;
        private final String clientId;
        private final String redirectUri;
        private final String codeChallenge;

        Consent(String value, String sessionId, String userName, String clientId, String redirectUri, String codeChallenge)
        {
            super(value, System.currentTimeMillis() + CONSENT_TTL_MS);
            this.sessionId = sessionId;
            this.userName = userName;
            this.clientId = clientId;
            this.redirectUri = redirectUri;
            this.codeChallenge = codeChallenge;
        }

        public boolean matches(String sessionId, String userName, String clientId, String redirectUri, String codeChallenge)
        {
            return this.sessionId.equals(sessionId) && this.userName.equals(userName) && this.clientId.equals(clientId)
                    && this.redirectUri.equals(redirectUri) && this.codeChallenge.equals(codeChallenge);
        }
    }

    /** A one-time authorization code issued by {@code /authorize}. */
    public static final class AuthCode extends Expiring
    {
        public final String clientId;
        public final String redirectUri;
        public final String codeChallenge;
        public final String userName;

        AuthCode(String value, String clientId, String redirectUri, String codeChallenge, String userName)
        {
            super(value, System.currentTimeMillis() + AUTH_CODE_TTL_MS);
            this.clientId = clientId;
            this.redirectUri = redirectUri;
            this.codeChallenge = codeChallenge;
            this.userName = userName;
        }
    }

    public static final class AccessToken extends Expiring
    {
        public final String userName;

        AccessToken(String value, String userName, long expiresAt)
        {
            super(value, expiresAt);
            this.userName = userName;
        }
    }

    static final class RefreshToken extends Expiring
    {
        final String clientId;
        final String userName;

        RefreshToken(String value, String clientId, String userName, long expiresAt)
        {
            super(value, expiresAt);
            this.clientId = clientId;
            this.userName = userName;
        }
    }

    public Consent issueConsent(String sessionId, String userName, String clientId, String redirectUri,
                                String codeChallenge)
    {
        purgeExpired();
        Consent consent = new Consent(CONSENT_PREFIX + randomToken(32), sessionId, userName, clientId, redirectUri,
                codeChallenge);
        consents.put(consent.value, consent);
        return consent;
    }

    /** Single use; null if unknown or expired. */
    public Consent consumeConsent(String value)
    {
        return value == null ? null : alive(consents.remove(value));
    }

    public AuthCode issueCode(String clientId, String redirectUri, String codeChallenge, String userName)
    {
        purgeExpired();
        AuthCode code = new AuthCode(CODE_PREFIX + randomToken(32), clientId, redirectUri, codeChallenge, userName);
        codes.put(code.value, code);
        return code;
    }

    /** Single use; null if unknown or expired. */
    public AuthCode consumeCode(String value)
    {
        return value == null ? null : alive(codes.remove(value));
    }

    static final class TokenPair
    {
        final AccessToken access;
        final String refresh;

        TokenPair(AccessToken access, String refresh)
        {
            this.access = access;
            this.refresh = refresh;
        }
    }

    TokenPair issueTokens(String clientId, String userName)
    {
        long now = System.currentTimeMillis();
        RefreshToken refresh = new RefreshToken(REFRESH_PREFIX + randomToken(32), clientId, userName,
                now + REFRESH_TOKEN_TTL_MS);
        AccessToken access = new AccessToken(TOKEN_PREFIX + randomToken(32), userName, now + ACCESS_TOKEN_TTL_MS);
        repository.issueTokens(tokenKey(refresh.value, REFRESH_PREFIX), refresh, tokenKey(access.value, TOKEN_PREFIX), access);
        return new TokenPair(access, refresh.value);
    }

    AccessToken renewAccessToken(RefreshToken refresh)
    {
        String refreshHash = tokenKey(refresh.value, REFRESH_PREFIX);
        AccessToken access = new AccessToken(TOKEN_PREFIX + randomToken(32), refresh.userName,
                Math.min(refresh.expiresAt, System.currentTimeMillis() + ACCESS_TOKEN_TTL_MS));
        return repository.renewAccessToken(refreshHash, tokenKey(access.value, TOKEN_PREFIX), access) ? access : null;
    }

    public AccessToken validate(String value)
    {
        String hash = tokenKey(value, TOKEN_PREFIX);
        return hash == null ? null : repository.findAccessToken(value, hash);
    }

    RefreshToken findRefreshToken(String value)
    {
        String hash = tokenKey(value, REFRESH_PREFIX);
        return hash == null ? null : repository.findRefreshToken(value, hash);
    }

    void revokeRefreshToken(String value)
    {
        repository.revokeGrant(tokenKey(value, REFRESH_PREFIX));
    }

    private static String tokenKey(String value, String prefix)
    {
        if (value == null || !value.startsWith(prefix) || value.length() != prefix.length() + 43) return null;
        return prefix + pkceChallenge(value);
    }

    /** The client id is generated here, so a client cannot pick a confusing one. */
    public RegisteredClient registerClient(List<String> redirectUris, String clientName)
    {
        RegisteredClient client = new RegisteredClient(CLIENT_PREFIX + randomToken(24), redirectUris, clientName,
                System.currentTimeMillis() + CLIENT_TTL_MS);
        repository.registerClient(client);
        return client;
    }

    public RegisteredClient findClient(String clientId)
    {
        return clientId == null || !clientId.startsWith(CLIENT_PREFIX) || clientId.length() != CLIENT_PREFIX.length() + 32
                ? null : repository.findClient(clientId);
    }

    /**
     * Null when the client may use the redirect URI, otherwise the reason. The URI must equal a registered one
     * exactly (open-redirect defense). Dynamically registered clients are looked up first, then the static list.
     */
    public String checkClient(String clientId, String redirectUri)
    {
        if (clientId == null || clientId.isEmpty()) return "missing client_id";

        List<String> uris;
        RegisteredClient dynamic = findClient(clientId);
        if (dynamic != null) uris = dynamic.redirectUris;
        else uris = McpOAuthConfig.staticClients().get(clientId);

        if (uris == null) return "unknown client_id";
        if (redirectUri == null || !uris.contains(redirectUri)) return "redirect_uri not registered for this client";
        return null;
    }

    /** The S256 code challenge of a verifier: BASE64URL(SHA-256(verifier)), RFC 7636. */
    public static String pkceChallenge(String verifier)
    {
        try
        {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(sha.digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        }
        catch (NoSuchAlgorithmException e)
        {
            throw new IllegalStateException(e);
        }
    }

    public static boolean pkceMatches(String challenge, String verifier)
    {
        if (challenge == null || verifier == null || verifier.isEmpty()) return false;
        return MessageDigest.isEqual(challenge.getBytes(StandardCharsets.US_ASCII),
                pkceChallenge(verifier).getBytes(StandardCharsets.US_ASCII));
    }

    private static <T extends Expiring> T alive(T item)
    {
        return item == null || item.expired() ? null : item;
    }

    private static String randomToken(int bytes)
    {
        byte[] buf = new byte[bytes];
        RANDOM.nextBytes(buf);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
    }

    void purgeExpired()
    {
        consents.values().removeIf(Expiring::expired);
        codes.values().removeIf(Expiring::expired);
    }
}
