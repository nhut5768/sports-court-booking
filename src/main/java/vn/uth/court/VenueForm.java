package vn.uth.court;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class VenueForm {
  @NotBlank @Size(max=100) private String name;
  /** Filled from the Google Maps link when left blank. */
  @Size(max=250) private String address;
  @Size(max=100) private String area;
  /** Google Maps link or "lat, lng"; blank removes the pin. */
  @Size(max=2000) private String mapLocation;
  public VenueForm() {}
  public VenueForm(Venue v){name=v.getName();address=v.getAddress();area=v.getArea();mapLocation=v.hasLocation()?v.getLocation().text().replace(",",", "):null;}
  public String getMapLocation(){return mapLocation;} public void setMapLocation(String v){mapLocation=v;}
  public String getName(){return name;} public void setName(String v){name=v;}
  public String getAddress(){return address;} public void setAddress(String v){address=v;}
  public String getArea(){return area;} public void setArea(String v){area=v;}
}
