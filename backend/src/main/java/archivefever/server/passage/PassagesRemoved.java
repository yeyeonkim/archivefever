package archivefever.server.passage;

import java.util.List;

/** These passages are gone, with the marks on them: whatever else hangs on them can go too. */
public record PassagesRemoved(List<Long> passageIds) {
}
