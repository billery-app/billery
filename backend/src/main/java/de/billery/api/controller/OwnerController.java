package de.billery.api.controller;

import de.billery.api.OwnerAlreadyExistsException;
import de.billery.api.dto.OwnerDto;
import de.billery.api.error.ErrorCode;
import de.billery.data.Owner;
import de.billery.repository.OwnerRepository;
import de.billery.service.BadRequestException;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/owners")
public class OwnerController {

  /** The length of {@code owner.logo_url}. */
  private static final int MAX_LOGO_URL = 2048;

  private final OwnerRepository ownerRepository;

  public OwnerController(OwnerRepository ownerRepository) {
    this.ownerRepository = ownerRepository;
  }

  @GetMapping
  public List<Owner> getAllOwners() {
    return ownerRepository.findAll();
  }

  @GetMapping("/primary")
  public ResponseEntity<Owner> getPrimaryOwner() {
    Owner owner = ownerRepository.findOwner();
    return owner != null ? ResponseEntity.ok(owner) : ResponseEntity.notFound().build();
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
    return ownerRepository.save(owner);
  }

  @PutMapping("/{id}")
  public ResponseEntity<Owner> updateOwner(
      @PathVariable Integer id, @RequestBody OwnerDto ownerDto) {
    Owner existing = ownerRepository.findById(id);
    if (existing == null) {
      return ResponseEntity.notFound().build();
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
    ownerRepository.update(updated);
    return ResponseEntity.ok(updated);
  }

  @DeleteMapping("/{id}")
  public ResponseEntity<Void> deleteOwner(@PathVariable Integer id) {
    ownerRepository.delete(id);
    return ResponseEntity.ok().build();
  }

  /**
   * The company logo as sent (#94): empty for none, otherwise the address the upload returned (an
   * {@code http(s)} URL or an absolute path such as {@code /uploads/…}). Anything else, or a longer
   * address than the column holds, is refused; the PDF renderer loads only uploads anyway.
   */
  private static String logoUrl(String value) {
    String url = value == null ? "" : value.strip();
    boolean address =
        url.isEmpty()
            || url.startsWith("/")
            || url.startsWith("https://")
            || url.startsWith("http://");
    if (!address || url.length() > MAX_LOGO_URL || url.startsWith("//")) {
      throw new BadRequestException(ErrorCode.OWNER_LOGO_INVALID.with());
    }
    return url;
  }

  /** The house number is optional (e.g. P.O. boxes); the entity stores 0 for "none". */
  private static int houseNumberOrZero(Integer houseNumber) {
    return houseNumber != null ? houseNumber : 0;
  }
}
