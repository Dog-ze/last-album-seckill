package com.album.last.config;
import com.album.last.user.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.mockito.Mockito.*;
class InitialAdminConfigTest {
 @Test void noPasswordDoesNotCreateAdmin() throws Exception {
  var users=mock(UserRepository.class); var encoder=mock(PasswordEncoder.class);
  new InitialAdminConfig(users,encoder).initAdminUser("").run();
  verifyNoInteractions(users,encoder);
 }
 @Test void existingAdminIsNotOverwritten() throws Exception {
  var users=mock(UserRepository.class); var encoder=mock(PasswordEncoder.class);
  when(users.existsByUsername("admin")).thenReturn(true);
  new InitialAdminConfig(users,encoder).initAdminUser("test-password").run();
  verify(users,never()).save(any()); verifyNoInteractions(encoder);
 }
 @Test void configuredPasswordIsEncoded() throws Exception {
  var users=mock(UserRepository.class); var encoder=mock(PasswordEncoder.class);
  when(encoder.encode("test-password")).thenReturn("hashed");
  new InitialAdminConfig(users,encoder).initAdminUser("test-password").run();
  verify(users).save(argThat(u -> "hashed".equals(u.getPassword()) && u.getRole()==UserRole.ADMIN));
 }
}