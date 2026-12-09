package vn.uth.court;

import jakarta.validation.Valid;
import java.security.Principal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Venue-scoped UI; booking, pricing, uploads and deletion remain in existing services. */
@Controller
public class OwnerVenueController {
  private final AccountService accounts;
  private final VenueRepository venues;
  private final VenueService venueService;
  private final CourtRepository courts;
  private final CourtImageRepository images;
  private final BookingRepository bookings;
  private final BookingService service;
  private final VenueLocator locator;
  public OwnerVenueController(AccountService accounts,VenueRepository venues,VenueService venueService,
      CourtRepository courts,CourtImageRepository images,BookingRepository bookings,BookingService service,VenueLocator locator){
    this.accounts=accounts;this.venues=venues;this.venueService=venueService;this.courts=courts;
    this.images=images;this.bookings=bookings;this.service=service;this.locator=locator;
  }
  /**
   * Read before any transaction: a short link is expanded and the address looked up over the network. Empty optional = no pin.
   * A blank address or area is filled from the Google Maps link, so the owner only has to paste it.
   */
  private Optional<GeoPoint> location(VenueForm f,BindingResult errors){
    boolean fill=blank(f.getAddress())||blank(f.getArea());
    Optional<VenueLocator.Located> found;
    try{found=locator.locate(f.getMapLocation(),fill);}
    catch(IllegalArgumentException e){errors.rejectValue("mapLocation","map",e.getMessage());return Optional.empty();}
    found.ifPresent(l->{if(blank(f.getAddress()))f.setAddress(l.address());if(blank(f.getArea()))f.setArea(l.area());});
    if(blank(f.getAddress()))errors.rejectValue("address","required","Nhập địa chỉ hoặc dán link Google Maps để hệ thống tự điền.");
    if(blank(f.getArea()))errors.rejectValue("area","required","Chọn khu vực.");
    return found.map(VenueLocator.Located::point);
  }
  private static boolean blank(String s){return s==null||s.isBlank();}
  /** Fills the venue form while the owner pastes a Google Maps link: pin, address, district and the place name. */
  @GetMapping(value="/owner/venues/locate",produces="application/json")
  @ResponseBody org.springframework.http.ResponseEntity<Map<String,Object>> locate(@RequestParam(defaultValue="") String link,Principal p){
    owner(p);
    try{
      VenueLocator.Located l=locator.locate(link,true).orElseThrow(()->new IllegalArgumentException("Dán link Google Maps của sân."));
      Map<String,Object> body=new LinkedHashMap<>();
      body.put("mapLocation",l.point().text().replace(",",", "));body.put("name",l.name());body.put("address",l.address());
      body.put("area",l.area());body.put("approximate",l.approximate());body.put("embedUrl",MapLinks.of(l.point(),null).embedUrl());
      return org.springframework.http.ResponseEntity.ok(body);
    }catch(IllegalArgumentException e){
      return org.springframework.http.ResponseEntity.badRequest().body(Map.of("message",e.getMessage()));
    }
  }
  public record VenueCard(Venue venue,int count,long active,CourtImage cover){
    public String status(){return count==0?"Chưa có sân con":active==0?"Tạm ngừng nhận đặt":"Đang nhận đặt";}
  }
  private Account owner(Principal p){
    Account a=accounts.current(p.getName());
    if(!a.canManageCourts())throw new AccessDeniedException("Không có quyền quản lý sân.");
    return a;
  }
  private Venue venue(Long id,Account owner){
    Venue v=venues.findById(id).orElseThrow(()->new NotFoundException("Không tìm thấy địa điểm."));
    if(!v.getOwner().getId().equals(owner.getId()))throw new AccessDeniedException("Địa điểm không thuộc bạn.");
    return v;
  }
  private Court court(Long id,Venue v,Account owner){
    Court c=service.requireCourt(id);service.requireOwner(c,owner);
    if(c.getVenue()==null || !c.getVenue().getId().equals(v.getId()))throw new AccessDeniedException("Sân không thuộc địa điểm này.");
    return c;
  }
  private LocalDate date(LocalDate requested){
    LocalDate d=requested==null?service.today():requested;service.checkDate(d);return d;
  }
  private Map<Long,CourtImage> covers(List<Court> children){
    Map<Long,CourtImage> result=new HashMap<>();
    if(!children.isEmpty())for(CourtImage image:images.findByCourtIdInOrderBySortOrderAsc(children.stream().map(Court::getId).toList()))result.putIfAbsent(image.getCourt().getId(),image);
    return result;
  }
  @GetMapping("/owner/venues")
  String list(Principal p,@RequestParam(defaultValue="false") boolean create,Model m){
    Account a=owner(p);
    List<Court> all=courts.findByOwnerIdOrderByIdDesc(a.getId()).stream().filter(c->!c.isDeleted()).toList();
    Map<Long,CourtImage> covers=covers(all);
    List<VenueCard> cards=venues.findByOwnerIdOrderByIdDesc(a.getId()).stream().map(v->{
      List<Court> children=all.stream().filter(c->c.getVenue()!=null&&c.getVenue().getId().equals(v.getId())).toList();
      CourtImage cover=children.stream().map(c->covers.get(c.getId())).filter(Objects::nonNull).findFirst().orElse(null);
      return new VenueCard(v,children.size(),children.stream().filter(Court::getActive).count(),cover);
    }).toList();
    m.addAttribute("venueCards",cards);m.addAttribute("workspaceView","courts");m.addAttribute("createVenue",create);
    if(!m.containsAttribute("venueForm"))m.addAttribute("venueForm",new VenueForm());
    return "owner-venues";
  }
  @GetMapping("/owner/venues/{venueId}")
  String manage(@PathVariable Long venueId,@RequestParam(required=false) Long courtId,
      @RequestParam(required=false) LocalDate date,@RequestParam(required=false) String panel,Principal p,Model m){
    Account a=owner(p);Venue v=venue(venueId,a);LocalDate d=date(date);
    if(panel!=null&&!Set.of("add","edit","venue").contains(panel))throw new IllegalArgumentException("Thao tác không hợp lệ.");
    List<Court> children=courts.findByVenueIdOrderByIdAsc(venueId).stream().filter(c->!c.isDeleted()).toList();
    Court selected=courtId==null?null:court(courtId,v,a);
    if(selected!=null&&selected.isDeleted()&&"edit".equals(panel))throw new NotFoundException("Sân con đã được xóa.");
    if(selected==null||selected.isDeleted())selected=children.stream().findFirst().orElse(null);
    if(selected!=null)selected=service.loadDetails(selected.getId());
    m.addAttribute("venue",v);m.addAttribute("children",children);m.addAttribute("childCovers",covers(children));
    m.addAttribute("scheduleCourt",selected);m.addAttribute("scheduleDate",d);m.addAttribute("lastDate",service.today().plusDays(AppConstants.MAX_BOOKING_DAYS));
    m.addAttribute("ownerSlots",selected==null?List.of():service.slots(selected,d));
    m.addAttribute("calendarBookings",selected==null?List.of():bookings.findByCourtIdAndPlayDate(selected.getId(),d).stream().filter(Booking::isActive).filter(b->!b.isHoldOverdue()).toList());
    m.addAttribute("workspaceView","courts");m.addAttribute("venueManage",true);m.addAttribute("panel",panel);
    if(!m.containsAttribute("venueForm"))m.addAttribute("venueForm",new VenueForm(v));
    if("add".equals(panel)||"edit".equals(panel)){
      boolean edit="edit".equals(panel);
      if(edit&&selected==null)throw new IllegalArgumentException("Chọn sân con để chỉnh sửa.");
      if(!m.containsAttribute("form")){
        CourtForm f=edit?new CourtForm(service.loadDetails(selected.getId())):new CourtForm();
        f.setVenueId(venueId);f.setVenueName(v.getName());f.setArea(v.getArea());f.setAddress(v.getAddress());
        m.addAttribute("form",f);
      }
      m.addAttribute("courtId",edit?selected.getId():null);
      m.addAttribute("courtImages",edit?service.loadDetails(selected.getId()).getImages():List.of());
      m.addAttribute("editorAction","/owner/venues/"+venueId+"/courts/save");
      m.addAttribute("editorBack",url(venueId,selected==null?null:selected.getId(),d));
    }
    return "owner-venue";
  }
  private String url(Long venue,Long selected,LocalDate d){return "/owner/venues/"+venue+"?date="+d+(selected==null?"":"&courtId="+selected);}
  private String back(Venue v,Long selected,LocalDate d){return "redirect:"+url(v.getId(),selected,d);}
  private Long context(Long selected,Venue v,Account a){if(selected!=null)court(selected,v,a);return selected;}
  @PostMapping("/owner/venues")
  String create(@Valid @ModelAttribute("venueForm") VenueForm f,BindingResult errors,Principal p,Model m,RedirectAttributes flash){
    Account a=owner(p);
    GeoPoint pin=errors.hasErrors()?null:location(f,errors).orElse(null);
    if(!errors.hasErrors())try{
      Venue v=venueService.create(f.getName(),f.getAddress(),f.getArea(),pin,a);
      flash.addFlashAttribute("success","Đã thêm địa điểm. Bạn có thể thêm sân con ngay.");return back(v,null,service.today());
    }catch(IllegalArgumentException e){errors.reject("venue",e.getMessage());}
    return list(p,true,m);
  }
  @PostMapping("/owner/venues/{venueId}/settings")
  String settings(@PathVariable Long venueId,@RequestParam(required=false) Long selectedCourtId,
      @RequestParam(required=false) LocalDate date,@Valid @ModelAttribute("venueForm") VenueForm f,BindingResult errors,
      Principal p,Model m,RedirectAttributes flash){
    Account a=owner(p);Venue v=venue(venueId,a);LocalDate d=date(date);context(selectedCourtId,v,a);
    GeoPoint pin=errors.hasErrors()?null:location(f,errors).orElse(null);
    if(!errors.hasErrors())try{
      venueService.update(venueId,f.getName(),f.getAddress(),f.getArea(),pin,a);
      flash.addFlashAttribute("success","Đã lưu thông tin chung của địa điểm.");return back(v,selectedCourtId,d);
    }catch(IllegalArgumentException e){errors.reject("venue",e.getMessage());}
    return manage(venueId,selectedCourtId,d,"venue",p,m);
  }
  @PostMapping("/owner/venues/{venueId}/courts/save")
  String save(@PathVariable Long venueId,@RequestParam(required=false) Long id,
      @RequestParam(required=false) Long selectedCourtId,@RequestParam(required=false) LocalDate date,
      @Valid @ModelAttribute("form") CourtForm f,BindingResult errors,
      @RequestParam(name="photos",required=false) List<MultipartFile> photos,Principal p,Model m,RedirectAttributes flash){
    Account a=owner(p);Venue v=venue(venueId,a);LocalDate d=date(date);context(selectedCourtId,v,a);
    if(id!=null&&court(id,v,a).isDeleted())throw new NotFoundException("Sân con đã được xóa.");
    if(f.getVenueId()!=null&&!f.getVenueId().equals(venueId))throw new AccessDeniedException("Sân không thuộc địa điểm này.");
    f.setVenueId(venueId);f.setAddress(v.getAddress());f.setArea(v.getArea());
    if(!errors.hasErrors())try{
      Court saved=service.saveCourt(id,f,a,photos==null?List.of():photos);
      flash.addFlashAttribute("success","Đã lưu thông tin sân con.");return back(v,selectedCourtId==null?saved.getId():selectedCourtId,d);
    }catch(IllegalArgumentException e){errors.reject("court",e.getMessage());}
    return manage(venueId,id==null?selectedCourtId:id,d,id==null?"add":"edit",p,m);
  }
  @PostMapping("/owner/venues/{venueId}/courts/{courtId}/delete")
  String delete(@PathVariable Long venueId,@PathVariable Long courtId,@RequestParam(required=false) Long selectedCourtId,
      @RequestParam(required=false) LocalDate date,Principal p,RedirectAttributes flash){
    Account a=owner(p);Venue v=venue(venueId,a);court(courtId,v,a);context(selectedCourtId,v,a);LocalDate d=date(date);
    try{service.deleteCourt(courtId,a);flash.addFlashAttribute("success","Đã xóa sân con khỏi nhận đặt mới. Lịch sử vẫn được giữ lại.");}
    catch(IllegalArgumentException e){flash.addFlashAttribute("error",e.getMessage());}
    return back(v,selectedCourtId,d);
  }
  @PostMapping("/owner/venues/{venueId}/courts/{courtId}/block")
  String block(@PathVariable Long venueId,@PathVariable Long courtId,@RequestParam LocalDate date,@RequestParam int hour,
      Principal p,RedirectAttributes flash){
    Account a=owner(p);Venue v=venue(venueId,a);court(courtId,v,a);LocalDate d=date(date);
    try{service.toggleBlock(courtId,d,hour,a);flash.addFlashAttribute("success","Đã cập nhật khung giờ.");}
    catch(IllegalArgumentException e){flash.addFlashAttribute("error",e.getMessage());}
    return back(v,courtId,d);
  }
  @PostMapping("/owner/venues/{venueId}/courts/{courtId}/images/{imageId}/delete")
  String deleteImage(@PathVariable Long venueId,@PathVariable Long courtId,@PathVariable Long imageId,
      @RequestParam(required=false) LocalDate date,Principal p,RedirectAttributes flash){
    Account a=owner(p);Venue v=venue(venueId,a);court(courtId,v,a);LocalDate d=date(date);
    try{service.deleteImage(courtId,imageId,a);flash.addFlashAttribute("success","Đã xóa ảnh sân con.");}
    catch(IllegalArgumentException e){flash.addFlashAttribute("error",e.getMessage());}
    return back(v,courtId,d)+"&panel=edit";
  }
}
