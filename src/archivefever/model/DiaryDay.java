package archivefever.model;

import java.time.LocalDate;

/** A day with something to read, and how many sentences. */
public record DiaryDay(LocalDate date,int count) {}
