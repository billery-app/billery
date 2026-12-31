package de.billery.api.controller;

import de.billery.api.OwnerAlreadyExistsException;
import de.billery.api.dto.OwnerDto;
import de.billery.api.error.ApiException;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.ErrorCode;
import de.billery.api.error.RequestErrorCode;
import de.billery.data.Owner;
import de.billery.repository.OwnerRepository;
import de.billery.tenant.ManagerAccess;
import de.billery.tenant.NoManagerAccess;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/owners")
public class OwnerController {

  /** The length of {@code owner.logo_url}. */
  private static final int MAX_LOGO_URL = 2048;

  private final ManagerAccess managers;
  private final OwnerRepository ownerRepository;

  public OwnerController(OwnerRepository ownerRepository) {
    this(ownerRepository, new NoManagerAccess());
  }

  /** Uses the access policy of the running application profile. */
  @Autowired
  public OwnerController(OwnerRepository ownerRepository, ManagerAccess managers) {
    this.managers = managers;
    this.ownerRepository = ownerRepository;
  }

  @GetMapping
  public List<Owner> getAllOwners() {
    return ownerRepository.findAll();
  }

  @GetMapping("/primary")
  public ResponseEntity<Owner> getPrimaryOwner() {
    Owner owner = ownerRepository.findOwner();
    if (owner == null) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_OWNER);
    }
    return ResponseEntity.ok(owner);
  }

  /**
   * Creates the owner. There is one owner per company; a second one answers 409 with a message
   * instead of the database's unique-constraint error (500).
   *
   * @param ownerDto the company master data
   * @return the created owner with its id
   */
  @PostMapping
  public Owner createOwner(@RequestBody OwnerDto ownerDto) {
    managers.requireCompanyProfile();
    if (ownerRepository.findOwner() != null) {
      throw new OwnerAlreadyExistsException();
    }
    Owner owner =
        new Owner(
            0,
            ownerDto.firstName(),
            ownerDto.lastName(),
            ownerDto.companyName(),
            ownerDto.companyType(),
            ownerDto.postalCode(),
            ownerDto.city(),
            ownerDto.street(),
            houseNumberOrZero(ownerDto.houseNumber()),
            ownerDto.phone(),
            ownerDto.email(),
            ownerDto.url(),
            ownerDto.taxId(),
            ownerDto.iban(),
            ownerDto.smallBusiness());
    owner.setLogoUrl(logoUrl(ownerDto.logoUrl()));
    CustomerPresetValidation.applyOwnerDefaults(owner, ownerDto);
    return ownerRepository.save(owner);
  }

  @PutMapping("/{id}")
  public ResponseEntity<Owner> updateOwner(
      @PathVariable Integer id, @RequestBody OwnerDto ownerDto) {
    managers.requireCompanyProfile();
    Owner existing = ownerRepository.findById(id);
    if (existing == null) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_OWNER);
    }
    Owner updated =
        new Owner(
            id,
            ownerDto.firstName(),
            ownerDto.lastName(),
            ownerDto.companyName(),
            ownerDto.companyType(),
            ownerDto.postalCode(),
            ownerDto.city(),
            ownerDto.street(),
            houseNumberOrZero(ownerDto.houseNumber()),
            ownerDto.phone(),
            ownerDto.email(),
            ownerDto.url(),
            ownerDto.taxId(),
            ownerDto.iban(),
            ownerDto.smallBusiness());
    updated.setLogoUrl(logoUrl(ownerDto.logoUrl()));
    CustomerPresetValidation.applyOwnerDefaults(updated, ownerDto);
    ownerRepository.update(updated);
    return ResponseEntity.ok(updated);
  }

  @DeleteMapping("/{id}")
  public ResponseEntity<Void> deleteOwner(@PathVariable Integer id) {
    managers.requireCompanyProfile();
    ownerRepository.delete(id);
    return ResponseEntity.ok().build();
  }

  /**
   * The company logo as sent (#94): empty for none, otherwise the address the upload returned
   * ({@code FileUploadController}: this server's address plus {@code /uploads/<name>}, in SaaS
   * {@code /uploads/<tenant>/<name>?sig=…}), absolute or as a path. Anything else (another path, a
   * foreign scheme, user information, {@code ..}) or a longer address than the column holds is
   * refused. The PDF renderer loads only uploads and {@code data:} images in any case.
   */
  private static String logoUrl(String value) {
    String url = value == null ? "" : value.strip();
    if (url.isEmpty()) {
      return url;
    }
    if (url.length() > MAX_LOGO_URL || !isUploadAddress(url)) {
      throw new BadRequestException(ErrorCode.OWNER_LOGO_INVALID.with());
    }
    return url;
  }

  /** An {@code http(s)} address or a path whose path is an upload ({@code /uploads/…}). */
  private static boolean isUploadAddress(String url) {
    try {
      java.net.URI uri = new java.net.URI(url);
      String scheme = uri.getScheme();
      boolean schemeOk =
          scheme == null
              ? uri.getRawAuthority() == null
              : ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                  && uri.getHost() != null;
      String path = uri.getRawPath();
      return schemeOk
          && uri.getRawUserInfo() == null
          && path != null
          && path.startsWith("/uploads/")
          && !path.contains("..")
          && !path.contains("%2e")
          && !path.contains("%2E");
    } catch (java.net.URISyntaxException e) {
      return false;
    }
  }

  /** The house number is optional (e.g. P.O. boxes); the entity stores 0 for "none". */
  private static int houseNumberOrZero(Integer houseNumber) {
    return houseNumber != null ? houseNumber : 0;
  }
}
