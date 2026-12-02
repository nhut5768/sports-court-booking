package vn.uth.court;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class VenueForm {
  @NotBlank @Size(max=100) private String name;
  @NotBlank @Size(max=250) private String address;
  @NotBlank @Size(max=100) private String area;
  public VenueForm() {}
  public VenueForm(Venue v){name=v.getName();address=v.getAddress();area=v.getArea();}
  public String getName(){return name;} public void setName(String v){name=v;}
  public String getAddress(){return address;} public void setAddress(String v){address=v;}
  public String getArea(){return area;} public void setArea(String v){area=v;}
}
