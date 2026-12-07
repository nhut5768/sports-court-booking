package vn.uth.court;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Google sign-in for the Android app. Google refuses to sign in inside an app's web view, so the app
 * opens Google in a browser tab and the signed-in account is handed back to the app's web view.
 *
 * <p>The app starts with a PKCE-style challenge (base64url SHA-256 of a secret verifier it keeps). After
 * Google signs the user in, the browser gets a one-time code, valid for two minutes, that it passes back
 * to the app. The app's web view then trades code + verifier for its own session. A code alone is useless
 * without the verifier, and each code works once.
 */
@Component
public class AppLoginHandoff {
 /** Session attribute holding the app's challenge while the browser signs in with Google. */
 static final String CHALLENGE = "sanNhaAppLoginChallenge";
 /** Marks an authentication made by trading a code, so the success handler treats it as a Google login. */
 static final String GOOGLE_APP = "google-app";
 /** Header the app sends when trading a code; a cross-site page cannot add it to a navigation. */
 static final String HEADER = "X-SanNha-App";
 static final String HEADER_VALUE = "google-login";
 static final Duration TTL = Duration.ofMinutes(2);

 private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
 private static final Pattern VERIFIER = Pattern.compile("[A-Za-z0-9._~-]{43,128}");

 private record Ticket(long accountId, String challenge, Instant expires) {}

 private final ConcurrentHashMap<String, Ticket> tickets = new ConcurrentHashMap<>();
 private final SecureRandom random = new SecureRandom();
 private final Clock clock;

 public AppLoginHandoff(Clock clock) { this.clock = clock; }

 static boolean validChallenge(String challenge) {
  return challenge != null && TOKEN.matcher(challenge).matches();
 }

 /** base64url(SHA-256(verifier)) without padding, as in RFC 7636 (S256). */
 static String challengeOf(String verifier) {
  try {
   byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
   return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
  } catch (NoSuchAlgorithmException e) {
   throw new IllegalStateException(e);
  }
 }

 /** A new one-time code for the account, bound to the app's challenge. */
 String issue(long accountId, String challenge) {
  if (!validChallenge(challenge)) throw new IllegalArgumentException("challenge");
  Instant now = clock.instant();
  tickets.values().removeIf(ticket -> !ticket.expires().isAfter(now));
  byte[] bytes = new byte[32];
  random.nextBytes(bytes);
  String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  tickets.put(code, new Ticket(accountId, challenge, now.plus(TTL)));
  return code;
 }

 /** The account the code was issued for, if the code is fresh, unused and the verifier matches it. */
 Optional<Long> consume(String code, String verifier) {
  if (code == null || !TOKEN.matcher(code).matches()) return Optional.empty();
  Ticket ticket = tickets.remove(code); // single use, even when the verifier is wrong
  if (ticket == null || !ticket.expires().isAfter(clock.instant())) return Optional.empty();
  if (verifier == null || !VERIFIER.matcher(verifier).matches()) return Optional.empty();
  boolean match = MessageDigest.isEqual(
      challengeOf(verifier).getBytes(StandardCharsets.US_ASCII),
      ticket.challenge().getBytes(StandardCharsets.US_ASCII));
  return match ? Optional.of(ticket.accountId()) : Optional.empty();
 }
}
