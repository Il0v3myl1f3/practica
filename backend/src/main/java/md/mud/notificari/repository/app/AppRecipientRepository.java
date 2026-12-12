package md.mud.notificari.repository.app;

import java.util.List;
import java.util.Optional;
import md.mud.notificari.domain.Recipient;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Destinatarii arhivati ({@code archivedAt} nenul) sunt scosi din liste, din
 * numaratori si din tintele trimiterii; raman doar ca sa nu rupa istoricul
 * livrarilor. Singura metoda care ii mai vede e {@code findByIdAndOrganizationId},
 * folosita de editare si stergere.
 */
public interface AppRecipientRepository extends JpaRepository<Recipient, Long> {
    @Query(
        "select distinct r from Recipient r left join fetch r.channelses left join fetch r.recipientGroup " +
        "where r.organization.id = :orgId and r.archivedAt is null order by r.lastName asc, r.firstName asc"
    )
    List<Recipient> findAllForOrganization(Long orgId);

    Optional<Recipient> findByIdAndOrganizationId(Long id, Long organizationId);

    Optional<Recipient> findByOrganizationIdAndEmailIgnoreCaseAndArchivedAtIsNull(Long organizationId, String email);

    /** Tintele unei trimiteri, cu canalele lor in acelasi query (altfel unul per destinatar). */
    @Query(
        "select distinct r from Recipient r left join fetch r.channelses " +
        "where r.organization.id = :orgId and r.archivedAt is null and r.id in :ids"
    )
    List<Recipient> findSendTargets(@Param("orgId") Long orgId, @Param("ids") List<Long> ids);

    /** [id grup, numar destinatari nearhivati], pentru numaratorile de pe ecranul Grupuri. */
    @Query(
        "select r.recipientGroup.id, count(r) from Recipient r " +
        "where r.organization.id = :orgId and r.archivedAt is null group by r.recipientGroup.id"
    )
    List<Object[]> countActiveByGroup(@Param("orgId") Long orgId);

    long countByOrganizationIdAndArchivedAtIsNull(Long organizationId);

    /** Include si arhivatii: tot tin FK-ul spre grup, l-ar rupe daca grupul e sters sub ei. */
    long countByRecipientGroupId(Long recipientGroupId);
}
