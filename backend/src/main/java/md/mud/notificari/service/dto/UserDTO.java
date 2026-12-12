package md.mud.notificari.service.dto;

import java.io.Serializable;
import md.mud.notificari.domain.User;

/**
 * A DTO representing a user, with only the public attributes.
 */
public record UserDTO(Long id, String login) implements Serializable {
    public UserDTO(User user) {
        this(user.getId(), user.getLogin());
    }
}
