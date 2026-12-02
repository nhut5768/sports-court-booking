package vn.uth.court;

/** Version must change whenever the published commitments change. */
public final class OwnerTerms {
 public static final String VERSION="2026-11-14.1";
 private OwnerTerms(){}
 public static void require(boolean accepted,String version){
  if(!accepted||!VERSION.equals(version))throw new IllegalArgumentException("Bạn cần đọc và đồng ý điều khoản chủ sân phiên bản hiện hành.");
 }
}
