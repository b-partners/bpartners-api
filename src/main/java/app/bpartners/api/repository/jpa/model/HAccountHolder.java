package app.bpartners.api.repository.jpa.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;

@Entity
@Table(name = "\"account_holder\"")
@Getter
@Setter
@ToString
@Builder(toBuilder = true)
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode
public class HAccountHolder implements Serializable {
  @Id private String id;

  @Column(name = "id_user")
  private String idUser;

  private String socialCapital;

  @Column(name = "tva_number")
  private String vatNumber;

  private String mobilePhoneNumber;
  private String email;
  private String website;
  private boolean subjectToVat = true;
  private String initialCashflow;

  private String name;
  private String registrationNumber;
  private String businessActivity;
  private String businessActivityDescription;
  private String feedbackLink;
  private String address;
  private String city;
  private String country;
  private String postalCode;
  private Double longitude;
  private Double latitude;
  private Integer townCode;
  private int prospectingPerimeter;
  private String otherConcernedEmail;
}
