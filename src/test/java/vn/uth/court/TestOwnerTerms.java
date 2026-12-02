package vn.uth.court;
/** Explicit acceptance for fixtures representing an already compliant owner. */
final class TestOwnerTerms {
 static void accept(Account a){if(a.isOwner()){a.setOwnerTermsVersion(OwnerTerms.VERSION);a.setOwnerTermsAcceptedAt(java.time.LocalDateTime.of(2026,11,14,0,0));}}
}
