package archivefever.server.feed;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface PassageCommentRepository extends JpaRepository<PassageComment, Long> {

	List<PassageComment> findByPassageIdIn(Collection<Long> passageIds);

}
