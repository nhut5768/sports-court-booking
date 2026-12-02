package vn.uth.court;

/** Binds authentication to an immutable account ID, never a reusable email. */
public interface AccountIdentity {
 Long accountId();
}
