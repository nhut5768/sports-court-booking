package vn.uth.court;
import jakarta.persistence.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.AccessDeniedException;

@Service
public class VenueService {
  @PersistenceContext private EntityManager em;
  private final CourtRepository courts;
  public VenueService(CourtRepository courts){this.courts=courts;}
  private void validate(String name,String address,String area){
    if(name==null || name.isBlank() || name.length()>100 || address==null || address.isBlank() || address.length()>250 || !AppConstants.AREAS.contains(area))throw new IllegalArgumentException("Tên, địa chỉ hoặc khu vực không hợp lệ.");
  }
  @Transactional
  public Venue create(String name,String address,String area,Account requested){return create(name,address,area,null,requested);}
  /** location: an already validated pin (see MapLocationParser), or null for none. */
  @Transactional
  public Venue create(String name,String address,String area,GeoPoint location,Account requested){
    Account owner=em.find(Account.class,requested.getId(),LockModeType.PESSIMISTIC_WRITE);
    if(owner==null || !owner.canManageCourts())throw new AccessDeniedException("Không có quyền quản lý địa điểm.");
    validate(name,address,area);
    Venue v=new Venue();v.setOwner(owner);v.setName(name.trim());v.setAddress(address.trim());v.setArea(area);v.setLocation(location);
    em.persist(v);return v;
  }
  /** Keeps the current map pin. */
  @Transactional
  public void update(Long id,String name,String address,String area,Account requested){update(id,name,address,area,false,null,requested);}
  /** Replaces the map pin; null removes it. */
  @Transactional
  public void update(Long id,String name,String address,String area,GeoPoint location,Account requested){update(id,name,address,area,true,location,requested);}
  private void update(Long id,String name,String address,String area,boolean setLocation,GeoPoint location,Account requested){
    Account owner=em.find(Account.class,requested.getId(),LockModeType.PESSIMISTIC_WRITE);
    Venue v=em.find(Venue.class,id,LockModeType.PESSIMISTIC_WRITE);
    if(owner==null || !owner.canManageCourts() || v==null || !v.getOwner().getId().equals(owner.getId()))throw new AccessDeniedException("Bạn không quản lý địa điểm này.");
    validate(name,address,area);
    v.setName(name.trim());v.setAddress(address.trim());v.setArea(area);
    if(setLocation)v.setLocation(location);
    for(Court c:courts.findByVenueIdOrderByIdAsc(id)){
      if(c.isDeleted())continue;
      Court locked=courts.lockById(c.getId()).orElseThrow();locked.setAddress(v.getAddress());locked.setArea(area);
    }
  }
}
