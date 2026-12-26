package ant.api;

import java.time.*;
import java.util.Objects;
import java.util.function.Supplier;

/** A manager belongs to one service and identity. Never replays an HTTP request. */
public final class AntTokenManager {
    public record Token(String value, Duration lifetime) {
        public Token {
            if (value == null || value.isBlank() || lifetime.isZero() || lifetime.isNegative())
                throw new IllegalArgumentException("Invalid token or lifetime");
        }
        @Override public String toString() { return "Token[redacted]"; }
    }
    private final Supplier<Token> source;
    private final Duration skew;
    private final Clock clock;
    private Instant renewAt;
    private AntAuth auth;

    public AntTokenManager(Supplier<Token> source) { this(source, Duration.ofSeconds(30), Clock.systemUTC()); }
    public AntTokenManager(Supplier<Token> source, Duration skew, Clock clock) {
        if (skew.isNegative()) throw new IllegalArgumentException("Negative token refresh margin");
        this.source = Objects.requireNonNull(source);
        this.skew = skew;
        this.clock = Objects.requireNonNull(clock);
    }

    public static AntTokenManager clientCredentials(AntAPI.Client client, String path, String id, String secret, String scope) {
        return new AntTokenManager(() -> {
            var json = AntAuth.exchange(client, path, id, secret, scope).json();
            return new Token(json.getString("$.access_token"), Duration.ofSeconds(json.getInt("$.expires_in")));
        });
    }

    public synchronized AntAuth current() {
        if (auth == null || !clock.instant().isBefore(renewAt)) refresh();
        return auth;
    }

    public synchronized AntAuth refresh() {
        Instant issued = clock.instant();
        Token token = source.get();
        Duration ttl = token.lifetime();
        Duration margin = skew.compareTo(ttl.dividedBy(2)) > 0 ? ttl.dividedBy(2) : skew;
        renewAt = issued.plus(ttl).minus(margin);
        auth = AntAuth.bearer(token.value());
        return auth;
    }

    public synchronized void invalidate() { auth = null; }
}
