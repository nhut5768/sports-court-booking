package vn.uth.court;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
public final class VietQr {
 private VietQr(){}
 public static String url(String bank,String account,String name,BigDecimal amount,String note){
  return "https://img.vietqr.io/image/"+bank+"-"+account+"-compact2.png?amount="+amount.toPlainString()
      +"&addInfo="+URLEncoder.encode(note,StandardCharsets.UTF_8)+"&accountName="+URLEncoder.encode(name,StandardCharsets.UTF_8);
 }
}
