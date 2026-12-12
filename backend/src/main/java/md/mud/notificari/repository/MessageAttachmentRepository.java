package md.mud.notificari.repository;

import md.mud.notificari.domain.MessageAttachment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MessageAttachmentRepository extends JpaRepository<MessageAttachment, Long> {
    long countByMessageId(Long messageId);
}
