package md.mud.notificari.repository;

import md.mud.notificari.domain.MessageChannel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MessageChannelRepository extends JpaRepository<MessageChannel, Long> {}
