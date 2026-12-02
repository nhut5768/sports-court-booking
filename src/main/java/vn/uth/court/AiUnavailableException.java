package vn.uth.court;

/** Public errors never contain upstream response bodies, prompts or credentials. */
public class AiUnavailableException extends RuntimeException {
  public enum Reason { CONNECTION, TIMEOUT, QUOTA, CONFIGURATION, BUSY, INCOMPLETE, INVALID_RESPONSE, BLOCKED,
    MISSING_KEY, INVALID_KEY, MISSING_MODEL, INVALID_MODEL, AUTHENTICATION, PERMISSION, MODEL, REQUEST, UPSTREAM, BACKEND }
  private final Reason reason;
  public record ProviderLimit(String scope,long retryAfterSeconds) {}
  private final ProviderLimit providerLimit;
  public AiUnavailableException() { this(Reason.CONNECTION); }
  public AiUnavailableException(Reason reason) { this(reason,null); }
  public AiUnavailableException(Reason reason,ProviderLimit limit) { super(message(reason)); this.reason=reason;this.providerLimit=limit; }
  public Reason reason() { return reason; }
  public ProviderLimit providerLimit(){return providerLimit;}
  private static String message(Reason reason) {
    return switch(reason) {
      case TIMEOUT -> "AI phản hồi quá lâu. Bạn có thể gửi lại câu hỏi; tin nhắn chủ sân vẫn hoạt động.";
      case QUOTA -> "AI đang giới hạn lượt gọi hoặc đã hết quota. Vui lòng thử lại sau; bạn vẫn có thể tìm sân trực tiếp.";
      case CONFIGURATION -> "Trợ lý chưa khả dụng vì máy chủ chưa cấu hình AI hợp lệ. Cần kiểm tra key hoặc model AI.";
      case MISSING_KEY -> "Máy chủ chưa cấu hình API key AI. Bạn vẫn có thể tìm sân và nhắn chủ sân.";
      case INVALID_KEY -> "Cấu hình API key AI có định dạng không hợp lệ. Cần kiểm tra trên máy chủ.";
      case MISSING_MODEL -> "Máy chủ chưa cấu hình model AI. Bạn vẫn có thể tìm sân và nhắn chủ sân.";
      case INVALID_MODEL -> "Tên model AI trong cấu hình không hợp lệ. Cần kiểm tra trên máy chủ.";
      case AUTHENTICATION -> "AI từ chối API key. Cần kiểm tra key còn hợp lệ trên máy chủ.";
      case PERMISSION -> "Key hoặc project chưa có quyền sử dụng AI. Cần kiểm tra quyền và hạn chế của project.";
      case MODEL -> "Model AI không khả dụng cho yêu cầu này. Cần kiểm tra tên model và hỗ trợ generateContent.";
      case REQUEST -> "AI từ chối định dạng yêu cầu từ máy chủ. Vui lòng thử lại sau khi cấu hình được kiểm tra.";
      case UPSTREAM -> "Dịch vụ AI đang gặp lỗi. Vui lòng thử lại sau.";
      case BACKEND -> "Máy chủ Sân Nhà gặp lỗi khi xử lý câu trả lời. Vui lòng thử lại sau.";
      case BUSY -> "Trợ lý đang bận. Vui lòng thử lại sau ít phút.";
      case INCOMPLETE -> "AI chưa trả lời đầy đủ. Bạn có thể gửi lại hoặc rút gọn câu hỏi.";
      case INVALID_RESPONSE -> "AI trả về dữ liệu chưa hợp lệ. Bạn có thể gửi lại câu hỏi.";
      case BLOCKED -> "AI không xử lý được nội dung này. Hãy hỏi về sân, giá hoặc lịch trống.";
      default -> "Chưa kết nối được AI. Vui lòng thử lại; bạn vẫn có thể tìm sân và nhắn chủ sân.";
    };
  }
}
