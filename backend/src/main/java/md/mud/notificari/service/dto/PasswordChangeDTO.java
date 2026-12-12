package md.mud.notificari.service.dto;

import java.io.Serializable;

/**
 * A DTO representing a password change required data - current and new password.
 */
public record PasswordChangeDTO(String currentPassword, String newPassword) implements Serializable {
    /** Mascat: LoggingAspect logheaza argumentele controllerelor, iar toString-ul implicit al unui record ar scrie parolele. */
    @Override
    public String toString() {
        return "PasswordChangeDTO{currentPassword=***, newPassword=***}";
    }
}
