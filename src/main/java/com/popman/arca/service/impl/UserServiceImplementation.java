package com.popman.arca.service.impl;

import com.popman.arca.dto.v1.user.ProfilePictureContent;
import com.popman.arca.dto.v1.user.UserUpdateRequest;
import com.popman.arca.entity.User;
import com.popman.arca.repository.UserRepository;
import com.popman.arca.service.UserService;
import com.popman.arca.service.audit.AuditService;
import static com.popman.arca.service.audit.AuditAction.*;
import com.popman.arca.service.media.UploadValidator;
import com.popman.arca.service.media.MediaStorage;
import com.popman.arca.service.verification.EmailVerificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import jakarta.transaction.Transactional;
import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;

@Service
public class UserServiceImplementation implements UserService {

  private static final Logger logger = LoggerFactory.getLogger(UserServiceImplementation.class);
  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final AuditService audit;
  private final EmailVerificationService emailVerification;
  private final UploadValidator uploadValidator = new UploadValidator();
  private final MediaStorage mediaStorage = new MediaStorage();

  @Value("${file.upload-dir:uploads}")
  private String uploadDir;

  @Value("${app.auth.allowed-email-domains:usc.edu.ph}")
  private List<String> allowedEmailDomains = List.of("usc.edu.ph");

  public UserServiceImplementation(UserRepository userRepository, PasswordEncoder passwordEncoder, AuditService audit) {
    this(userRepository, passwordEncoder, audit, null);
  }

  @Autowired
  public UserServiceImplementation(UserRepository userRepository, PasswordEncoder passwordEncoder, AuditService audit,
                                   EmailVerificationService emailVerification) {
    this.userRepository = userRepository;
    this.passwordEncoder = passwordEncoder;
    this.audit = audit;
    this.emailVerification = emailVerification;
  }

  @Override
  public User getUserV1(Long userId) {
    try {
      logger.debug("Fetching user with ID: {}", userId);
      return userRepository.findById(userId)
          .orElseThrow(() -> new NoSuchElementException("User not found with ID: " + userId));
    } catch (IllegalArgumentException | NoSuchElementException e) {
      logger.error("Error fetching user: {}", e.getMessage());
      throw e;
    }
  }

  @Override
  public List<User> getAllUserV1() {
    try {
      logger.debug("Fetching all users");
      return userRepository.findAll();
    } catch (Exception e) {
      logger.error("Error fetching all users: {}", e.getMessage());
      throw new RuntimeException("Failed to fetch users", e);
    }
  }

  @Override
  public List<User> searchUsersV1(String query) {
    if (query == null || query.trim().length() < 2) {
      throw new IllegalArgumentException("Search query must contain at least 2 characters");
    }
    String escaped = query.trim()
        .replace("!", "!!")
        .replace("%", "!%")
        .replace("_", "!_");
    return userRepository.search(escaped, PageRequest.of(0, 20));
  }

  @Override
  @Transactional
  public String createUserV1(User user) {
    try {
      logger.debug("Creating new user: {}", user != null ? user.getEmail() : null);
      if (user != null && user.getEmail() != null) {
        user.setEmail(user.getEmail().strip().toLowerCase(java.util.Locale.ROOT));
      }
      validateUser(user);
      validateAllowedRegistrationDomain(user.getEmail());
      user.setId(null);

      if (userRepository.findByEmail(user.getEmail()) != null) {
        throw new IllegalArgumentException("User with email " + user.getEmail() + " already exists");
      }

      user.setPassword(passwordEncoder.encode(user.getPassword()));

      user.setRoles(new HashSet<>(Set.of("ROLE_USER")));
      logger.debug("Assigned ROLE_USER to new user");

      boolean verificationRequired = emailVerification != null && emailVerification.isEnabled();
      user.setEmailVerifiedAt(verificationRequired
          ? null
          : java.time.LocalDateTime.now(java.time.ZoneOffset.UTC));

      User savedUser = userRepository.save(user);
      if (verificationRequired) {
        emailVerification.issueForNewUser(savedUser);
      }
      logger.info("User created successfully with ID: {} and roles: {}",
          savedUser.getId(), savedUser.getRoles());

      return verificationRequired
          ? "Account created. Check your email to verify your account."
          : "User created successfully with ID: " + savedUser.getId();
    } catch (IllegalArgumentException e) {
      logger.error("Validation error creating user: {}", e.getMessage());
      throw e;
    } catch (Exception e) {
      logger.error("Error creating user: {}", e.getMessage());
      throw new RuntimeException("Error creating user: " + e.getMessage());
    }
  }

  @Override
  @Transactional
  public String createAdminV1(User user) {
    try {
      logger.debug("Creating new admin user: {}", user.getEmail());
      validateUser(user);
      user.setId(null);

      if (userRepository.findByEmail(user.getEmail()) != null) {
        throw new IllegalArgumentException("User with email " + user.getEmail() + " already exists");
      }

      user.setPassword(passwordEncoder.encode(user.getPassword()));

      Set<String> roles = new HashSet<>();
      roles.add("ROLE_USER");
      roles.add("ROLE_ADMIN");
      user.setRoles(roles);

      User savedUser = userRepository.save(user);
      logger.info("Admin created successfully with ID: {} and roles: {}",
          savedUser.getId(), savedUser.getRoles());
      audit.success(ADMIN_CREATED, savedUser.getId());

      return "Admin created successfully with ID: " + savedUser.getId();
    } catch (IllegalArgumentException e) {
      logger.error("Validation error creating admin: {}", e.getMessage());
      throw e;
    } catch (Exception e) {
      logger.error("Error creating admin: {}", e.getMessage());
      throw new RuntimeException("Error creating admin: " + e.getMessage());
    }
  }

  @Override
  @Transactional
  public String promoteToAdminV1(Long userId) {
    try {
      logger.debug("Promoting user {} to admin", userId);
      validateId(userId);

      User user = userRepository.findById(userId)
          .orElseThrow(() -> new NoSuchElementException("User not found with ID: " + userId));

      if (user.getRoles().contains("ROLE_ADMIN")) {
        throw new IllegalArgumentException("User is already an admin");
      }

      user.addRole("ROLE_ADMIN");
      userRepository.save(user);
      audit.roleChanged(ROLE_ADDED, userId, "ROLE_ADMIN");

      logger.info("User {} promoted to admin successfully", userId);
      return "User promoted to admin successfully";
    } catch (IllegalArgumentException | NoSuchElementException e) {
      logger.error("Error promoting user to admin: {}", e.getMessage());
      throw e;
    } catch (Exception e) {
      logger.error("Unexpected error promoting user: {}", e.getMessage());
      throw new RuntimeException("Failed to promote user", e);
    }
  }

  @Override
  @Transactional
  public String demoteFromAdminV1(Long userId) {
    try {
      logger.debug("Demoting user {} from admin", userId);
      validateId(userId);

      User user = userRepository.findById(userId)
          .orElseThrow(() -> new NoSuchElementException("User not found with ID: " + userId));

      if (!user.getRoles().contains("ROLE_ADMIN")) {
        throw new IllegalArgumentException("User is not an admin");
      }

      if (user.getRoles().size() == 1) {
        throw new IllegalArgumentException("Cannot remove the last role from user");
      }

      user.removeRole("ROLE_ADMIN");
      userRepository.save(user);
      audit.roleChanged(ROLE_REMOVED, userId, "ROLE_ADMIN");

      logger.info("User {} demoted from admin successfully", userId);
      return "User demoted from admin successfully";
    } catch (IllegalArgumentException | NoSuchElementException e) {
      logger.error("Error demoting user from admin: {}", e.getMessage());
      throw e;
    } catch (Exception e) {
      logger.error("Unexpected error demoting user: {}", e.getMessage());
      throw new RuntimeException("Failed to demote user", e);
    }
  }

  @Override
  @Transactional
  public String addRoleToUserV1(Long userId, String role) {
    try {
      logger.debug("Adding role {} to user {}", role, userId);
      validateId(userId);
      validateRole(role);

      User user = userRepository.findById(userId)
          .orElseThrow(() -> new NoSuchElementException("User not found with ID: " + userId));

      if (user.getRoles().contains(role)) {
        throw new IllegalArgumentException("User already has role: " + role);
      }

      user.addRole(role);
      userRepository.save(user);
      audit.roleChanged(ROLE_ADDED, userId, role);

      logger.info("Role {} added to user {} successfully", role, userId);
      return "Role added successfully";
    } catch (IllegalArgumentException | NoSuchElementException e) {
      logger.error("Error adding role to user: {}", e.getMessage());
      throw e;
    } catch (Exception e) {
      logger.error("Unexpected error adding role: {}", e.getMessage());
      throw new RuntimeException("Failed to add role", e);
    }
  }

  @Override
  @Transactional
  public String removeRoleFromUserV1(Long userId, String role) {
    try {
      logger.debug("Removing role {} from user {}", role, userId);
      validateId(userId);
      validateRole(role);

      User user = userRepository.findById(userId)
          .orElseThrow(() -> new NoSuchElementException("User not found with ID: " + userId));

      if (!user.getRoles().contains(role)) {
        throw new IllegalArgumentException("User does not have role: " + role);
      }

      if (user.getRoles().size() == 1) {
        throw new IllegalArgumentException("Cannot remove the last role from user. User must have at least one role.");
      }

      user.removeRole(role);
      userRepository.save(user);
      audit.roleChanged(ROLE_REMOVED, userId, role);

      logger.info("Role {} removed from user {} successfully", role, userId);
      return "Role removed successfully";
    } catch (IllegalArgumentException | NoSuchElementException e) {
      logger.error("Error removing role from user: {}", e.getMessage());
      throw e;
    } catch (Exception e) {
      logger.error("Unexpected error removing role: {}", e.getMessage());
      throw new RuntimeException("Failed to remove role", e);
    }
  }

  @Override
  @Transactional
  public String updateProfilePictureV1(Long userId, MultipartFile file) {
    return updatePicture(userId, file, false);
  }

  @Override
  @Transactional
  public String updateCoverPictureV1(Long userId, MultipartFile file) {
    return updatePicture(userId, file, true);
  }

  private String updatePicture(Long userId, MultipartFile file, boolean cover) {
    Path target = null;
    String directory = cover ? "cover-pictures" : "profile-pictures";
    try {
      validateId(userId);
      var upload = uploadValidator.validate(file, true);
      User user = userRepository.findByIdForUpdate(userId)
          .orElseThrow(() -> new NoSuchElementException("User not found"));
      String filename = java.util.UUID.randomUUID() + upload.extension();
      String relativePath = directory + "/" + filename;
      target = mediaStorage.destination(uploadDir, directory, filename);
      Files.write(target, upload.bytes(), java.nio.file.StandardOpenOption.CREATE_NEW);
      Path written = target;
      String oldPath = cover ? user.getCoverPicture() : user.getProfilePicture();
      boolean synchronizedTransaction = TransactionSynchronizationManager.isSynchronizationActive();
      if (synchronizedTransaction) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
          @Override public void afterCommit() { deleteOldPicture(oldPath, directory); }
          @Override public void afterCompletion(int status) {
            if (status != STATUS_COMMITTED) cleanupProfilePicture(written);
          }
        });
      }
      if (cover) user.setCoverPicture(relativePath);
      else user.setProfilePicture(relativePath);
      userRepository.saveAndFlush(user);
      audit.success(cover ? COVER_CHANGED : AVATAR_CHANGED, userId);
      if (!synchronizedTransaction) deleteOldPicture(oldPath, directory);
      return relativePath;
    } catch (IOException e) {
      if (target != null) cleanupProfilePicture(target);
      throw new RuntimeException("Failed to save " + (cover ? "cover" : "profile") + " picture", e);
    } catch (RuntimeException e) {
      if (target != null) cleanupProfilePicture(target);
      throw e;
    }
  }

  @Override
  public ProfilePictureContent getProfilePictureV1(Long userId) {
    return getPicture(userId, false);
  }

  @Override
  public ProfilePictureContent getCoverPictureV1(Long userId) {
    return getPicture(userId, true);
  }

  @Override
  @Transactional
  public void deleteCoverPictureV1(Long userId) {
    validateId(userId);
    User user = userRepository.findByIdForUpdate(userId)
        .orElseThrow(() -> new NoSuchElementException("User not found"));
    String oldPath = user.getCoverPicture();
    if (oldPath == null) return;
    user.setCoverPicture(null);
    userRepository.saveAndFlush(user);
    audit.success(COVER_REMOVED, userId);
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override public void afterCommit() { deleteOldPicture(oldPath, "cover-pictures"); }
      });
    } else deleteOldPicture(oldPath, "cover-pictures");
  }

  private ProfilePictureContent getPicture(Long userId, boolean cover) {
    validateId(userId);
    User user = userRepository.findById(userId)
        .orElseThrow(() -> new NoSuchElementException("User not found with ID: " + userId));

    String storedPath = cover ? user.getCoverPicture() : user.getProfilePicture();
    if (storedPath == null || storedPath.isBlank()) {
      throw new NoSuchElementException("Profile picture not found");
    }

    try {
      Path candidate = mediaStorage.existing(uploadDir, storedPath, cover ? "cover-pictures" : "profile-pictures");
      if (!Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)) {
        throw new NoSuchElementException("Profile picture not found");
      }
      String contentType = contentTypeForExtension(candidate);
      return new ProfilePictureContent(Files.readAllBytes(candidate), contentType);
    } catch (IOException | InvalidPathException | SecurityException e) {
      throw new NoSuchElementException("Profile picture not found", e);
    }
  }

  @Override
  @Transactional
  public String updateUserV1(Long userId, UserUpdateRequest request) {
    try {
      logger.debug("Updating user with ID: {}", userId);
      validateId(userId);

      User existingUser = userRepository.findById(userId)
          .orElseThrow(() -> new NoSuchElementException("User not found with ID: " + userId));

      if (request.getFirstName() != null && !request.getFirstName().trim().isEmpty()) {
        existingUser.setFirstName(request.getFirstName());
      }
      if (request.getLastName() != null && !request.getLastName().trim().isEmpty()) {
        existingUser.setLastName(request.getLastName());
      }
      if (request.getCourse() != null) {
        existingUser.setCourse(request.getCourse());
      }
      if (request.getDepartment() != null) {
        existingUser.setDepartment(request.getDepartment());
      }
      if (request.getBio() != null) {
        existingUser.setBio(request.getBio());
      }

      userRepository.save(existingUser);
      logger.info("User with ID: {} updated successfully", userId);

      return "User updated successfully with ID " + userId;

    } catch (IllegalArgumentException | NoSuchElementException e) {
      logger.error("Error updating user: {}", e.getMessage());
      throw e;
    } catch (Exception e) {
      logger.error("Unexpected error updating user: {}", e.getMessage());
      throw new RuntimeException("Failed to update user", e);
    }
  }

  @Override
  @Transactional
  public String deleteUserv1(Long userId) {
    try {
      logger.debug("Deleting user with Id: {}", userId);
      validateId(userId);

      User user = userRepository.findByIdForUpdate(userId)
          .orElseThrow(() -> new IllegalArgumentException("User does not exist or is already deleted"));
      userRepository.delete(user);
      audit.success(USER_DELETED, userId);
      logger.info("User with ID {} deleted successfully (soft delete)", userId);
      return "User deleted successfully";

    } catch (IllegalArgumentException e) {
      logger.error("Error deleting user {}: {}", userId, e.getMessage());
      throw e;
    } catch (Exception e) {
      logger.error("Unexpected error deleting user {}: {}", userId, e.getMessage());
      throw new RuntimeException("Failed to delete user", e);
    }
  }

  private void validateAllowedRegistrationDomain(String email) {
    if (allowedEmailDomains == null || allowedEmailDomains.isEmpty()) {
      return;
    }
    int at = email.lastIndexOf('@');
    String domain = at >= 0 ? email.substring(at + 1).toLowerCase(java.util.Locale.ROOT) : "";
    boolean allowed = allowedEmailDomains.stream()
        .filter(d -> d != null && !d.isBlank())
        .map(d -> d.strip().toLowerCase(java.util.Locale.ROOT))
        .anyMatch(domain::equals);
    if (!allowed) {
      throw new IllegalArgumentException("Registration is restricted to @usc.edu.ph email addresses.");
    }
  }

  private void validateUser(User user) {
    if (user == null) {
      throw new IllegalArgumentException("User cannot be null");
    }
    if (user.getEmail() == null || user.getEmail().trim().isEmpty()) {
      throw new IllegalArgumentException("Email cannot be null or empty");
    }
    if (!user.getEmail().matches("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")) {
      throw new IllegalArgumentException("Invalid email format");
    }
    if ((user.getFirstName() == null || user.getFirstName().trim().isEmpty()) &&
        (user.getLastName() == null || user.getLastName().trim().isEmpty())) {
      throw new IllegalArgumentException("At least first name or last name must be provided");
    }

    validatePassword(user.getPassword());
  }

  private void validateId(Long userId) {
    if (userId == null) {
      throw new IllegalArgumentException("User ID cannot be null");
    }
    if (userId <= 0) {
      throw new IllegalArgumentException("User ID must be a positive number");
    }
  }

  private void validatePassword(String password) {
    if (password == null || password.trim().isEmpty()) {
      throw new IllegalArgumentException("Password cannot be empty");
    }
    if (password.length() < 8) {
      throw new IllegalArgumentException("Password must be at least 8 characters long");
    }
    if (!password.matches(".*[A-Z].*")) {
      throw new IllegalArgumentException("Password must contain at least one uppercase letter");
    }
    if (!password.matches(".*[a-z].*")) {
      throw new IllegalArgumentException("Password must contain at least one lowercase letter");
    }
    if (!password.matches(".*\\d.*")) {
      throw new IllegalArgumentException("Password must contain at least one number");
    }
  }

  private void validateRole(String role) {
    if (role == null || role.trim().isEmpty()) {
      throw new IllegalArgumentException("Role cannot be null or empty");
    }
    if (!role.startsWith("ROLE_")) {
      throw new IllegalArgumentException("Role must start with 'ROLE_' prefix (e.g., ROLE_ADMIN, ROLE_USER)");
    }
    if (!role.matches("^ROLE_[A-Z_]+$")) {
      throw new IllegalArgumentException("Role name must be in format: ROLE_UPPERCASE_WITH_UNDERSCORES");
    }
  }

  private void deleteOldPicture(String storedPath, String directory) {
    if (storedPath == null || storedPath.isBlank()) return;
    try {
      Files.deleteIfExists(mediaStorage.existing(uploadDir, storedPath, directory));
    } catch (IOException | InvalidPathException | SecurityException e) {
      logger.warn("Could not remove previous user image");
    }
  }

  private void cleanupProfilePicture(Path path) {
    try { Files.deleteIfExists(path); }
    catch (IOException e) { logger.warn("Could not clean up profile picture"); }
  }

  private String contentTypeForExtension(Path path) {
    String name = path.getFileName().toString().toLowerCase();
    if (name.endsWith(".jpg") || name.endsWith(".jpeg")) {
      return "image/jpeg";
    }
    if (name.endsWith(".png")) {
      return "image/png";
    }
    if (name.endsWith(".webp")) {
      return "image/webp";
    }
    throw new NoSuchElementException("Profile picture not found");
  }

}
