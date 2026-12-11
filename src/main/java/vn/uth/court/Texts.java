package vn.uth.court;

/** Small string checks done with plain loops, so untrusted input can never trigger regex backtracking. */
final class Texts {
  private static final String REGEX_WHITESPACE=" \t\n\u000B\f\r";

  private Texts() {}

  /** Removes every trailing character that appears in {@code chars}, e.g. "/" or ".!?". */
  static String stripTrailing(String value,String chars) {
    int end=value.length();
    while(end>0&&chars.indexOf(value.charAt(end-1))>=0)end--;
    return value.substring(0,end);
  }

  /**
   * Same rule as the regex {@code [^\s@]+@[^\s@]+\.[^\s@]+} on the whole value: one "@" with text before it,
   * no whitespace, and a domain holding a "." that is neither its first nor its last character.
   */
  static boolean plausibleEmail(String value) {
    int at=value.indexOf('@');
    if(at<=0||at!=value.lastIndexOf('@'))return false;
    for(int i=0;i<value.length();i++)if(REGEX_WHITESPACE.indexOf(value.charAt(i))>=0)return false;
    String domain=value.substring(at+1);
    int dot=domain.indexOf('.',1);
    return dot>0&&dot<domain.length()-1;
  }
}
