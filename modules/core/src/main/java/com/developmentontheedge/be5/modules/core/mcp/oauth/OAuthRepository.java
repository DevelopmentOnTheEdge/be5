package com.developmentontheedge.be5.modules.core.mcp.oauth;

import com.developmentontheedge.be5.database.DbService;
import com.developmentontheedge.be5.modules.core.mcp.oauth.OAuthTokenStore.AccessToken;
import com.developmentontheedge.be5.modules.core.mcp.oauth.OAuthTokenStore.RefreshToken;
import com.developmentontheedge.be5.modules.core.mcp.oauth.OAuthTokenStore.RegisteredClient;

import javax.json.bind.Jsonb;
import javax.json.bind.JsonbBuilder;
import java.util.Arrays;
import java.util.List;

/** Stores registrations and hashed OAuth tokens in the application's database. */
final class OAuthRepository
{
    private static final Jsonb JSON = JsonbBuilder.create();

    private final DbService db;

    OAuthRepository(DbService db)
    {
        this.db = db;
    }

    synchronized void registerClient(RegisteredClient client)
    {
        db.useTransaction(connection ->
        {
            db.update("DELETE FROM mcp_oauth_clients WHERE expires_at <= ?", System.currentTimeMillis());
            if (db.countFrom("mcp_oauth_clients") >= OAuthTokenStore.MAX_CLIENTS)
            {
                List<String> oldestFirst = db.scalarList(
                        "SELECT client_id FROM mcp_oauth_clients ORDER BY expires_at, client_id");
                int excess = Math.max(0, oldestFirst.size() - OAuthTokenStore.MAX_CLIENTS + 1);
                for (String id : oldestFirst.subList(0, excess))
                {
                    db.update("DELETE FROM mcp_oauth_clients WHERE client_id = ?", id);
                }
            }
            db.update("INSERT INTO mcp_oauth_clients (client_id, client_name, redirect_uris, expires_at) VALUES (?, ?, ?, ?)",
                    client.value, client.clientName, JSON.toJson(client.redirectUris), client.expiresAt);
        });
    }

    RegisteredClient findClient(String clientId)
    {
        return db.select("SELECT client_id, client_name, redirect_uris, expires_at FROM mcp_oauth_clients"
                + " WHERE client_id = ? AND expires_at > ?", row ->
        {
            if (!clientId.equals(row.getString("client_id"))) return null;
            List<String> redirects = Arrays.asList(JSON.fromJson(row.getString("redirect_uris"), String[].class));
            String name = row.getString("client_name");
            return new RegisteredClient(clientId, redirects, name == null ? "" : name, row.getLong("expires_at"));
        }, clientId, System.currentTimeMillis());
    }

    void issueTokens(String refreshHash, RefreshToken refresh, String accessHash, AccessToken access)
    {
        db.useTransaction(connection ->
        {
            purgeExpiredTokens(System.currentTimeMillis());
            db.update("INSERT INTO mcp_oauth_refresh_tokens (token_hash, client_id, user_name, expires_at) VALUES (?, ?, ?, ?)",
                    refreshHash, refresh.clientId, refresh.userName, refresh.expiresAt);
            insertAccessToken(accessHash, refreshHash, access.expiresAt);
        });
    }

    boolean renewAccessToken(String refreshHash, String accessHash, AccessToken access)
    {
        return db.inTransaction(connection ->
        {
            long now = System.currentTimeMillis();
            purgeExpiredTokens(now);
            if (db.countFrom("mcp_oauth_refresh_tokens WHERE token_hash = ? AND expires_at > ?", refreshHash, now) == 0)
            {
                return false;
            }
            insertAccessToken(accessHash, refreshHash, access.expiresAt);
            return true;
        });
    }

    private void insertAccessToken(String accessHash, String refreshHash, long expiresAt)
    {
        db.update("INSERT INTO mcp_oauth_access_tokens (token_hash, refresh_hash, expires_at) VALUES (?, ?, ?)",
                accessHash, refreshHash, expiresAt);
    }

    AccessToken findAccessToken(String value, String hash)
    {
        long now = System.currentTimeMillis();
        return db.select("SELECT r.user_name, a.expires_at FROM mcp_oauth_access_tokens a"
                + " JOIN mcp_oauth_refresh_tokens r ON a.refresh_hash = r.token_hash"
                + " WHERE a.token_hash = ? AND a.expires_at > ? AND r.expires_at > ?",
                row -> new AccessToken(value, row.getString("user_name"), row.getLong("expires_at")), hash, now, now);
    }

    RefreshToken findRefreshToken(String value, String hash)
    {
        return db.select("SELECT client_id, user_name, expires_at FROM mcp_oauth_refresh_tokens"
                + " WHERE token_hash = ? AND expires_at > ?",
                row -> new RefreshToken(value, row.getString("client_id"), row.getString("user_name"),
                        row.getLong("expires_at")), hash, System.currentTimeMillis());
    }

    void revokeGrant(String refreshHash)
    {
        db.useTransaction(connection ->
        {
            db.update("DELETE FROM mcp_oauth_refresh_tokens WHERE token_hash = ?", refreshHash);
            db.update("DELETE FROM mcp_oauth_access_tokens WHERE refresh_hash = ?", refreshHash);
        });
    }

    private void purgeExpiredTokens(long now)
    {
        db.update("DELETE FROM mcp_oauth_refresh_tokens WHERE expires_at <= ?", now);
        db.update("DELETE FROM mcp_oauth_access_tokens WHERE expires_at <= ?", now);
    }
}
