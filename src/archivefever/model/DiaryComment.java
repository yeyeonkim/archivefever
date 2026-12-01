package archivefever.model;

import java.time.Instant;

/** A one-line comment on a sentence; the handle is shown with the "@". */
public record DiaryComment(String authorHandle,String text,Instant createdAt) {}
