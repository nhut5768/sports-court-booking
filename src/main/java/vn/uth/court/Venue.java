package vn.uth.court;

import jakarta.persistence.*;

/** Địa điểm chung; Court tiếp tục là đơn vị lịch/giá để giữ nguyên lịch sử. */
@Entity
@Table(name="venues")
public class Venue {
  @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
  @ManyToOne(optional=false) private Account owner;
  @Column(nullable=false,length=100) private String name;
  @Column(nullable=false,length=250) private String address;
  @Column(nullable=false,length=100) private String area;
  @Column(length=2000) private String description;
  @Column(nullable=false) private long lastCourtNumber;
  /** Optional Google Maps pin; both null when the owner has not set it. */
  @Column(precision=9,scale=6) private java.math.BigDecimal latitude;
  @Column(precision=9,scale=6) private java.math.BigDecimal longitude;
  public long allocateCourtNumber(java.util.List<Court> existing) {
    // Include soft-deleted courts and legacy names, without renaming them.
    for(Court court:existing) {
      var match=java.util.regex.Pattern.compile("(?:^| - )Sân ([0-9]+)$").matcher(court.getName());
      if(match.find()) {
        try {lastCourtNumber=Math.max(lastCourtNumber,Long.parseLong(match.group(1)));}
        catch(NumberFormatException ignored) { }
      }
    }
    return lastCourtNumber=Math.addExact(lastCourtNumber,1);
  }
  public Long getId(){return id;}
  public Account getOwner(){return owner;} public void setOwner(Account v){owner=v;}
  public String getName(){return name;} public void setName(String v){name=v;}
  public String getAddress(){return address;} public void setAddress(String v){address=v;}
  public String getArea(){return area;} public void setArea(String v){area=v;}
  public String getDescription(){return description;} public void setDescription(String v){description=v;}
  public java.math.BigDecimal getLatitude(){return latitude;}
  public java.math.BigDecimal getLongitude(){return longitude;}
  public GeoPoint getLocation(){return latitude==null||longitude==null?null:new GeoPoint(latitude,longitude);}
  public void setLocation(GeoPoint p){latitude=p==null?null:p.latitude();longitude=p==null?null:p.longitude();}
  public boolean hasLocation(){return getLocation()!=null;}
  public MapLinks map(){return MapLinks.of(getLocation(),address);}
}
