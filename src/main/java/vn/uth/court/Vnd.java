package vn.uth.court;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;
public final class Vnd {
 private Vnd(){}
 public static String format(BigDecimal amount){return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount)+" VNĐ";}
}
