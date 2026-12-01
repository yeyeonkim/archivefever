package archivefever.server.feed;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface PassageStampRepository extends JpaRepository<PassageStamp, Long> {

	Optional<PassageStamp> findByPassageIdAndUserId(long passageId, String userId);

	List<PassageStamp> findByPassageIdIn(Collection<Long> passageIds);

}
