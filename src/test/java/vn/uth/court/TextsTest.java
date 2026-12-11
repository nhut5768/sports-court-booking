package vn.uth.court;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Random;
import org.junit.jupiter.api.Test;

class TextsTest {
  @Test
  void stripTrailingRemovesOnlyTheListedCharactersAtTheEnd() {
    assertThat(Texts.stripTrailing("https://api.example.com/v1///","/")).isEqualTo("https://api.example.com/v1");
    assertThat(Texts.stripTrailing("còn sân không?!.","!?.")).isEqualTo("còn sân không");
    assertThat(Texts.stripTrailing("a/b","/")).isEqualTo("a/b");
    assertThat(Texts.stripTrailing("///","/")).isEmpty();
    assertThat(Texts.stripTrailing("","/")).isEmpty();
  }

  @Test
  void plausibleEmailAcceptsOrdinaryAddressesAndRejectsBrokenOnes() {
    assertThat(Texts.plausibleEmail("chu.san+1@gmail.com")).isTrue();
    assertThat(Texts.plausibleEmail("a@b.c")).isTrue();
    assertThat(Texts.plausibleEmail("a@.bc")).isFalse();
    assertThat(Texts.plausibleEmail("a@bc.")).isFalse();
    assertThat(Texts.plausibleEmail("@b.com")).isFalse();
    assertThat(Texts.plausibleEmail("a@@b.com")).isFalse();
    assertThat(Texts.plausibleEmail("a@b@c.com")).isFalse();
    assertThat(Texts.plausibleEmail("a b@c.com")).isFalse();
    assertThat(Texts.plausibleEmail("a@localhost")).isFalse();
  }

  /** The loop replaced the regex [^\s@]+@[^\s@]+\.[^\s@]+ (which backtracks on long input): same answers. */
  @Test
  void plausibleEmailMatchesThePreviousRegexOnRandomInput() {
    String[] parts={"a","b",".","@"," ","x.y","@b","\t","1","-","..","c.d"};
    var random=new Random(7);
    for(int i=0;i<20000;i++){
      var value=new StringBuilder();
      for(int k=1+random.nextInt(7);k>0;k--)value.append(parts[random.nextInt(parts.length)]);
      String s=value.toString();
      // The old regex is the reference on purpose; inputs here are at most ~30 characters.
      assertThat(Texts.plausibleEmail(s)).as(s).isEqualTo(s.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")); // NOSONAR java:S8786
    }
  }
}
