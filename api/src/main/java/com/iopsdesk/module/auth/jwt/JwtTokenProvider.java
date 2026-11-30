package com.iopsdesk.module.auth.jwt;

import com.iopsdesk.module.auth.dto.TokenVO;
import com.iopsdesk.module.auth.security.LoginUser;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * access 30 分钟 + refresh 7 天双 token；kid 头 + 密钥 Map 支持多密钥轮换。
 * JWT_KEYS 格式：kid1=b64:<base64>,kid2=<至少32字节的原始字符串>
 */
@Slf4j
@Component
public class JwtTokenProvider {

    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    @Value("${app.jwt.keys}")
    private String keysConfig;

    @Value("${app.jwt.active-kid:}")
    private String activeKidConfig;

    @Value("${app.jwt.access-minutes:30}")
    private long accessMinutes;

    @Value("${app.jwt.refresh-days:7}")
    private long refreshDays;

    private final Map<String, SecretKey> keys = new LinkedHashMap<>();
    private String activeKid;

    @PostConstruct
    public void init() {
        if (keysConfig == null || keysConfig.isBlank()) {
            throw new IllegalStateException("JWT_KEYS 未配置，拒绝以默认密钥启动");
        }
        for (String part : keysConfig.split(",")) {
            String item = part.trim();
            int idx = item.indexOf('=');
            if (idx <= 0 || idx == item.length() - 1) {
                throw new IllegalArgumentException("JWT_KEYS 格式错误，应为 kid=secret,kid2=secret2");
            }
            String kid = item.substring(0, idx).trim();
            String secret = item.substring(idx + 1).trim();
            byte[] bytes = secret.startsWith("b64:")
                    ? Decoders.BASE64.decode(secret.substring(4))
                    : secret.getBytes(StandardCharsets.UTF_8);
            if (bytes.length < 32) {
                throw new IllegalArgumentException("JWT_KEYS 中 kid=" + kid + " 的密钥少于 32 字节");
            }
            keys.put(kid, Keys.hmacShaKeyFor(bytes));
        }
        activeKid = (activeKidConfig == null || activeKidConfig.isBlank())
                ? keys.keySet().iterator().next()
                : activeKidConfig.trim();
        if (!keys.containsKey(activeKid)) {
            throw new IllegalArgumentException("JWT_ACTIVE_KID=" + activeKid + " 不在 JWT_KEYS 中");
        }
        log.info("JWT 密钥已加载 {} 把，当前签名 kid={}", keys.size(), activeKid);
    }

    public TokenVO issue(LoginUser user) {
        long now = System.currentTimeMillis();
        String access = issue(user, TYPE_ACCESS, now + accessMinutes * 60_000L);
        String refresh = issue(user, TYPE_REFRESH, now + refreshDays * 24 * 60 * 60_000L);
        return new TokenVO(access, refresh, accessMinutes * 60L);
    }

    public LoginUser parseAccess(String token) {
        return toLoginUser(parse(token, TYPE_ACCESS));
    }

    public LoginUser parseRefresh(String token) {
        return parseRefreshToken(token).user();
    }

    /** 带 jti/过期时间的 refreshToken 解析，供登出吊销与刷新轮换使用。 */
    public ParsedToken parseRefreshToken(String token) {
        Claims claims = parse(token, TYPE_REFRESH);
        return new ParsedToken(toLoginUser(claims), claims.getId(), claims.getExpiration());
    }

    public record ParsedToken(LoginUser user, String jti, Date expiration) {
    }

    private String issue(LoginUser user, String type, long expireAt) {
        return Jwts.builder()
                .header().add("kid", activeKid).and()
                .subject(user.getUsername())
                .claim("typ", type)
                .claim("groups", user.getGroups())
                .claim("superAdmin", user.isSuperAdmin())
                .claim("srv", user.getServer())
                .claim("lsrv", user.getLoginServer())
                // 用户令牌版本：管理员强制下线后，旧令牌的 ver 会落后于控制库
                .claim("ver", user.getTokenVersion())
                .id(UUID.randomUUID().toString())
                .issuedAt(new Date())
                .expiration(new Date(expireAt))
                .signWith(keys.get(activeKid), Jwts.SIG.HS256)
                .compact();
    }

    private Claims parse(String token, String expectedType) {
        Jws<Claims> jws = Jwts.parser()
                .keyLocator(header -> {
                    Object kid = header.get("kid");
                    Key key = keys.get(String.valueOf(kid));
                    if (key == null) {
                        throw new io.jsonwebtoken.security.SignatureException("未知 kid: " + kid);
                    }
                    return key;
                })
                .build()
                .parseSignedClaims(token);
        String type = jws.getPayload().get("typ", String.class);
        if (!expectedType.equals(type)) {
            throw new io.jsonwebtoken.security.SignatureException("token 类型不匹配");
        }
        return jws.getPayload();
    }

    private LoginUser toLoginUser(Claims claims) {
        List<String> groups = new ArrayList<>();
        Object raw = claims.get("groups");
        if (raw instanceof Collection<?> collection) {
            for (Object item : collection) {
                groups.add(String.valueOf(item));
            }
        }
        boolean superAdmin = Boolean.TRUE.equals(claims.get("superAdmin", Boolean.class));
        // 旧 token 没有 srv/lsrv 声明，解析为 null，由 filter 回落到默认 server
        String server = claims.get("srv", String.class);
        String loginServer = claims.get("lsrv", String.class);
        LoginUser user = new LoginUser(claims.getSubject(), groups, superAdmin, server, loginServer);
        // 升级前签发的旧 token 没有 ver 声明，按 0 处理；与“控制库无版本记录”一致，升级不会踢人
        Integer version = claims.get("ver", Integer.class);
        user.setTokenVersion(version == null ? 0 : version);
        return user;
    }
}