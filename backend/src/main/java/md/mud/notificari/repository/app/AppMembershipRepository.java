package md.mud.notificari.repository.app;

import java.util.Optional;
import md.mud.notificari.domain.Membership;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AppMembershipRepository extends JpaRepository<Membership, Long> {
    @Query("select m.organization.id from Membership m where m.user.login = :login order by m.id asc limit 1")
    Optional<Long> findOrganizationIdByLogin(@Param("login") String login);
}
