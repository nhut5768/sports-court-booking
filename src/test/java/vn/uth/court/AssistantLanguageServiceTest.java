package vn.uth.court;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The deterministic grammar: court/order numbers, hour ranges and trailing punctuation. */
class AssistantLanguageServiceTest {
  private AssistantLanguageService language;
  private AssistantFlowService flow;

  @BeforeEach
  void setUp() {
    var catalog=mock(AssistantCatalogService.class);when(catalog.areas()).thenReturn(List.of());
    var booking=mock(BookingService.class);when(booking.today()).thenReturn(LocalDate.of(2026,12,11));
    var json=new ObjectMapper();
    language=new AssistantLanguageService(json,catalog,booking);
    flow=new AssistantFlowService(json,booking,mock(AssistantSearchService.class),mock(CourtRepository.class));
  }

  @Test
  void readsOrderAndCourtNumbersWrittenInDifferentWays() {
    var order=language.parse("Chi tiết đơn số 42 giúp mình").orElseThrow();
    assertThat(order.path("bookingId").asLong()).isEqualTo(42);
    assertThat(order.path("action").asText()).isEqualTo("order_details");
    assertThat(language.parse("booking #7?").orElseThrow().path("bookingId").asLong()).isEqualTo(7);
    var court=language.parse("Sân số 15 còn trống không").orElseThrow();
    assertThat(court.path("courtId").asLong()).isEqualTo(15);
    assertThat(language.parse("mã sân #3 có tiện ích gì").orElseThrow().path("courtId").asLong()).isEqualTo(3);
    assertThat(language.parse("đơn 123456789012345678901 nhé").map(o->o.has("bookingId")).orElse(false)).isFalse();
  }

  @Test
  void readsHourRangesWithOrWithoutUnits() {
    var hours=language.parse("Sân số 2 còn trống từ 18h - 20h không").orElseThrow().path("hours");
    assertThat(hours).hasSize(2);
    assertThat(hours.get(0).asInt()).isEqualTo(18);
    assertThat(hours.get(1).asInt()).isEqualTo(19);
    assertThat(language.parse("sân số 2 còn trống 7 đến 9 giờ").orElseThrow().path("hours")).hasSize(2);
    assertThat(language.parse("sân số 2 còn trống 7giờ-9giờ").orElseThrow().path("hours")).hasSize(2);
  }

  @Test
  void ignoresTrailingPunctuation() {
    assertThat(language.parse("Xin chào!!!").orElseThrow().path("action").asText()).isEqualTo("help");
    assertThat(language.parse("tìm sân?!")).isEmpty();
    assertThat(flow.local("Tìm sân!!",null)).get().extracting(AssistantFlowService.Command::action).isEqualTo("start");
    assertThat(flow.local("Rẻ hơn...",null)).get().extracting(AssistantFlowService.Command::action).isEqualTo("cheaper");
  }
}
