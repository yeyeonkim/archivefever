# 친구 소식 피드 (Our Diary) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 친구들이 저장한 문장이 날짜별 링 바인더 페이지로 보이고, 도장, 한 줄 댓글, 숨기기, 반응 알림이 되는 친구 소식 피드를 만든다.

**Architecture:** 서버에 새 패키지 `archivefever.server.feed`를 두고, 문장(Passage)은 기존 `passage` 패키지가 계속 소유한다. 피드는 PassageService가 내주는 날짜 범위 조회와 FriendService의 친구 id 목록으로 보기 규칙 B를 계산한다. Swing은 `FriendPanel` 안에 새 `DiaryPanel`을 기본 화면으로 끼우고, `Social` 인터페이스에 피드 메서드를 더한다.

**Tech Stack:** Spring Boot 3 + JPA + H2 (`ddl-auto=update`), JUnit 5 + AssertJ + RestClient (`*FlowTests`), Swing (Java 17 release, 빌드 도구 없음, `backend` Gradle의 `compileSwing`), Flutter (`mobile/`).

**Spec:** `docs/superpowers/specs/2026-12-01-friend-feed-design.md`

## Global Constraints

- 앱 UI 문구는 영어만. 한국어는 사용자 내용(문장, 댓글, 책 제목)에만. (접근성 이름 `getAccessibleContext().setAccessibleName`은 기존처럼 한국어 허용)
- 아이디, 댓글, 작성자 줄 색은 검은 잉크 `#211B17`. 빨간 라벨, 파란 잉크 금지.
- 라벨 글꼴은 기존 `typewriter(size)`, 한국어 내용은 `AppFonts.body(size)`.
- 날짜 경계는 `Asia/Seoul`. 그날 안에서는 최신 글이 위.
- 도장 종류: `INK_HEART`, `WOW`, `LAUGH`, `TEARS`, `ANGRY`. 한 사람이 한 글에 도장 하나.
- 댓글: 공백 정리(`\s+` → 한 칸, strip) 후 1~60자, 한 줄.
- 숨긴 글(`hidden=true`)은 친구에게 글, 도장, 댓글, 사진 조각, 달력 수, `wrote`, `newer`/`older` 모두에서 빠진다. 작성자 본인에게는 "Hidden from friends"와 함께 보인다.
- 업로드 파일은 `archivefever.data-dir` 아래 `passages/{passageId}.jpg`.
- Flutter(`mobile/`)는 팀원 코드: Task 10 시작 전에 팀원에게 알린다.
- 브랜치 `sujin`에서만 커밋. main에 직접 커밋, push 금지. 커밋 메시지 끝에 `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- `src/archivefever/ui/navigation/AppShell.java`는 건드리지 않는다 (열린 PR #8이 크게 고치는 파일). 빈 화면의 `archive a sentence`는 이번엔 문구만 보이고 이동 연결은 PR #8 머지 뒤로 미룬다.
- 피드 쪽 실패가 문장 저장, 서재 같은 핵심 흐름을 막으면 안 된다.
- 커밋은 기능 하나가 테스트를 통과할 때마다 하나씩. 여러 기능을 한 커밋에 묶지 않는다 (Task 2, 6, 8은 커밋이 여러 개).
- 12/3 필수: Task 1~10. 여유 있으면: Task 11 (휘는 책장 넘기기), Task 12 (폴드 양면).

## Review Focus

1. **친구를 끊은 뒤:** 끊긴 친구의 글, 그 사람이 내 글에 단 도장과 댓글이 내 피드에서 사라져야 한다 (데이터는 남음). → Task 4 `endedFriendshipHidesTheirEntriesAndReactions`
2. **숨긴 글을 id로 직접 찌르기:** 친구가 숨긴 글에 도장, 댓글, 사진 요청을 보내면 404. → Task 2 `aHiddenPassageIsGoneForFriends`, Task 5 `clipFollowsVisibility`
3. **자정 근처 글:** `2026-12-01T15:30:00Z`는 서울 기준 12월 2일 글이다. → Task 4 `dayOfUsesSeoulTime`
4. **이상한 댓글:** 공백만, 61자, 줄바꿈 포함 → 앞의 둘은 400, 줄바꿈은 한 칸으로. → Task 2 `aCommentIsOneShortLine`
5. **깨진 사진 입력:** `photo` 없음, base64 깨짐, `lines` 비었거나 0~1 밖 → 문장은 201로 저장되고 `hasClip=false`. → Task 5 `aBadPhotoStillSavesThePassage`

---

## 파일 구조

**서버 (`backend/src/main/java/archivefever/server/`)**
- Modify `passage/Passage.java`: `hidden`, `clipFile` 컬럼.
- Modify `passage/PassageService.java`: 날짜 범위 조회, 숨기기, 삭제 이벤트 발행.
- Create `passage/PassagesRemoved.java`: 문장 삭제 이벤트.
- Create `passage/PassageClips.java`: 사진 자르기와 파일 저장, 읽기.
- Modify `passage/PassageController.java`: `photo`, `lines` 받기.
- Modify `friend/FriendService.java`: `friendIds`.
- Modify `notification/Notification.java`, `NotificationService.java`: 새 Kind, `passageId`.
- Create `feed/PassageStamp.java`, `feed/PassageStampRepository.java`, `feed/PassageComment.java`, `feed/PassageCommentRepository.java`.
- Create `feed/FeedService.java`: 보기 규칙, 반응, 페이지 조립.
- Create `feed/FeedController.java`: `/api/feed/**`.

**서버 테스트 (`backend/src/test/java/archivefever/server/`)**
- Create `feed/FeedFlowTests.java`, `feed/FeedDayTests.java`, `passage/PassageClipTests.java`.

**Swing (`src/`)**
- Create `archivefever/model/DiaryPage.java` (레코드 묶음: `DiaryPage`, `DiaryEntry`, `DiaryMember`, `StampCount`, `DiaryComment`, `DiaryDay`, `Stamp` enum).
- Modify `archivefever/model/Notice.java`, `archivefever/social/Social.java`, `ServerSocial.java`, `archivefever/mock/DemoSocial.java`.
- Create `archivefever/ui/screens/DiaryPanel.java` (머리말, 바인더, 글 목록, 날짜 링크, 빈 화면).
- Create `archivefever/ui/components/BinderPage.java` (3분할 바인더 그리기 + 속지 스크롤 영역).
- Create `archivefever/ui/components/StampTray.java`, `DiaryCalendar.java`.
- Modify `archivefever/ui/screens/FriendPanel.java`: `View.DIARY` 기본.
- Create `src/FeedSmokeTest.java`.
- Resources: `src/resources/images/social/binder.png`, `stamp-ink-heart.png`, `stamp-wow.png`, `stamp-laugh.png`, `stamp-tears.png`, `stamp-angry.png`.

**Flutter**
- Modify `mobile/lib/screens/shell_screen.dart`.

## 명령어

- 서버 테스트 하나: `cd backend && ./gradlew test --tests 'archivefever.server.feed.FeedFlowTests'` (PowerShell이면 `.\gradlew.bat`)
- 서버 전체: `cd backend && ./gradlew test`
- Swing 컴파일: `cd backend && ./gradlew compileSwing`
- Swing 스모크 (Git Bash): `rm -rf build/smoke && javac -encoding UTF-8 -d build/smoke $(find src -name '*.java') && java -cp "build/smoke;src" FeedSmokeTest`

---

### Task 0: 설계 문서와 계획 커밋

- [ ] **Step 1: 커밋**

```bash
git add docs/superpowers/specs/2026-12-01-friend-feed-design.md docs/superpowers/plans/2026-12-01-friend-feed.md
git commit -m "docs: 친구 소식 피드 설계와 구현 계획"
```

---

### Task 1: Passage 숨기기, 날짜 조회, 삭제 이벤트

**Files:**
- Modify: `backend/src/main/java/archivefever/server/passage/Passage.java`
- Modify: `backend/src/main/java/archivefever/server/passage/PassageService.java`
- Create: `backend/src/main/java/archivefever/server/passage/PassagesRemoved.java`
- Modify: `backend/src/main/java/archivefever/server/friend/FriendService.java`
- Test: `backend/src/test/java/archivefever/server/feed/FeedDayTests.java` (이 Task에서는 서비스 수준 테스트만)

**Interfaces:**
- Produces:
  - `Passage`: `@Column Boolean hidden` (nullable), `@Column(name="clip_file", length=64) String clipFile`; `boolean hidden()` (null → false), `void hide(boolean)`, `String clipFile()`, `void clipped(String file)`.
  - `PassageService.DatedPassage(long id, String userId, String isbn13, Integer page, String text, Instant createdAt, boolean hidden, boolean hasClip)` (public record)
  - `PassageService.collectedBetween(Collection<String> userIds, Instant from, Instant until) -> List<DatedPassage>` (from 포함, until 미포함, createdAt 내림차순)
  - `PassageService.dated(long passageId) -> Optional<DatedPassage>`
  - `PassageService.setHidden(String userId, long passageId, boolean hidden)`: 남의 글이거나 없으면 `ApiError.notFound("PASSAGE_NOT_FOUND")`.
  - `record PassagesRemoved(List<Long> passageIds)` (public): `delete`와 `on(ShelfBookRemoved)`가 지운 뒤 발행.
  - `FriendService.friendIds(String me) -> List<String>` (수락된 친구의 user id).
  - `PassageRepository.findByUserIdInAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(Collection<String>, Instant, Instant)`.

- [ ] **Step 1: 실패하는 테스트 작성** (`FeedDayTests`, `@SpringBootTest` + `@ActiveProfiles("test")`, 서비스 주입)

```java
@Test void hidingIsForTheOwnerOnly() {
    library.add("hana", BOOK); library.add("dool", BOOK);
    long id = passages.add("hana", BOOK, 3, "숨길 문장.").id();
    passages.setHidden("hana", id, true);
    assertThat(passages.dated(id)).get().extracting(PassageService.DatedPassage::hidden).isEqualTo(true);
    assertThatThrownBy(() -> passages.setHidden("dool", id, false)).isInstanceOf(ApiError.class);
}
@Test void collectedBetweenIsNewestFirstAndHalfOpen() {
    // 두 문장 저장 후 [now-1h, now+1h) 범위로 조회 → 최신이 먼저, 다른 사람 글 제외
}
@Test void deletingAPassageAnnouncesIt() {
    // @RecordApplicationEvents 로 PassagesRemoved(List.of(id)) 발행 확인 (delete, ShelfBookRemoved 둘 다)
}
```

`BOOK`은 스텁 책 `"9791100000205"`처럼 다른 테스트와 겹치지 않는 ISBN. 사용자 "hana", "dool"은 `SignedIn.cookie(port, name)`로 먼저 만들어 둔다 (`users.signInForDevelopment` 직접 호출도 가능).

- [ ] **Step 2: 실행해서 실패 확인**: `./gradlew test --tests 'archivefever.server.feed.FeedDayTests'` → 컴파일 실패 (`setHidden` 없음).
- [ ] **Step 3: 위 Interfaces대로 구현.** `delete`와 `on(ShelfBookRemoved)`에 `ApplicationEventPublisher`를 주입해 `events.publishEvent(new PassagesRemoved(ids))`. `friendIds`는 `friends()`와 같은 조회에서 `otherThan(me)`만 모은다.
- [ ] **Step 4: 통과 확인**: 같은 명령 → PASS. 이어서 `./gradlew test --tests '*PassageFlowTests' --tests '*SwapFlowTests'` → PASS (기존 동작 유지).
- [ ] **Step 5: 커밋**: `git commit -m "feat(server): 문장 숨기기, 날짜 범위 조회, 삭제 이벤트"`

---

### Task 2: 도장, 한 줄 댓글, 숨기기 API와 쓰기 권한

**Files:**
- Create: `feed/PassageStamp.java`, `feed/PassageStampRepository.java`, `feed/PassageComment.java`, `feed/PassageCommentRepository.java`, `feed/FeedService.java`, `feed/FeedController.java`
- Test: `backend/src/test/java/archivefever/server/feed/FeedFlowTests.java`

**Interfaces:**
- Consumes: Task 1 전부.
- Produces:
  - `PassageStamp` 테이블 `passage_stamp`: `id`, `passage_id`, `user_id`(64), `kind`(VARCHAR 12, `@Enumerated(STRING)` + `@JdbcTypeCode(VARCHAR)`), `created_at`; `@UniqueConstraint(passage_id, user_id)`.
  - `PassageComment` 테이블 `passage_comment`: `id`, `passage_id`, `user_id`, `text`(60), `created_at`; 인덱스 `passage_id`.
  - `FeedService.Stamp` enum: `INK_HEART, WOW, LAUGH, TEARS, ANGRY`.
  - `FeedService.canSee(String viewer, DatedPassage p) -> boolean`: `p.userId == viewer` 또는 (`friendIds(viewer)`에 있고 `!p.hidden`).
  - `FeedService.stamp(String viewer, long passageId, Stamp kind)`, `unstamp(String viewer, long passageId)`, `comment(String viewer, long passageId, String text)`, `setHidden(String viewer, long passageId, boolean hidden)`. 볼 수 없으면 `ApiError.notFound("PASSAGE_NOT_FOUND")`. 댓글 규칙 위반은 `ApiError.badRequest("INVALID_COMMENT")`.
  - `@EventListener on(PassagesRemoved)`: 그 글들의 도장, 댓글 삭제.
  - 엔드포인트 (모두 204): `PUT /api/feed/passages/{id}/stamp` `{"kind":"WOW"}`, `DELETE /api/feed/passages/{id}/stamp`, `POST /api/feed/passages/{id}/comments` `{"text":"..."}`, `PUT /api/feed/passages/{id}/hidden` `{"hidden":true}`. 알 수 없는 kind는 400.

- [ ] **Step 1: 실패하는 테스트 작성** (`FeedFlowTests`, `SwapFlowTests`의 `friendsWith`, `shelve`, `collect` 도우미를 이 클래스에 복사해 씀)

```java
@Test void friendsCanStampAndWriteALine() {
    RestClient a = friendsWith("fa1", "fb1"); RestClient b = SignedIn.client(port, "fb1");
    shelve("fa1", BOOK); long p = collect(a, BOOK, 5, "문장.");
    assertThat(stamp(b, p, "WOW")).isEqualTo(204);
    assertThat(stamp(b, p, "LAUGH")).isEqualTo(204);           // 바꾸기
    assertThat(comment(b, p, "이거 교환독서 하자!")).isEqualTo(204);
    assertThat(unstamp(b, p)).isEqualTo(204);
}
@Test void strangersCannotReact() {
    // 친구 아닌 "fc2"가 stamp, comment → 404
}
@Test void aHiddenPassageIsGoneForFriends() {
    // 작성자가 hidden=true → 친구 stamp/comment 404, 작성자 본인 stamp 204
    // 남이 hidden 바꾸기 → 404
}
@Test void aCommentIsOneShortLine() {
    // "   " → 400, "가".repeat(61) → 400, "가".repeat(60) → 204, "한\n줄" → 204 (저장된 text는 Task 4에서 "한 줄"로 확인)
}
@Test void unknownStampKindIsRefused() { /* {"kind":"LOVE"} → 400 */ }
```

- [ ] **Step 2: 실패 확인**: `./gradlew test --tests 'archivefever.server.feed.FeedFlowTests'` → 404/컴파일 실패.
- [ ] **Step 3: Interfaces대로 구현.** `FeedController`는 `CurrentUser`로 viewer id를 얻는다 (`PassageController`와 같은 방식). 도장은 `findByPassageIdAndUserId`로 있으면 kind만 바꾼다.
- [ ] **Step 4: 통과 확인**: 같은 명령 → PASS.
- [ ] **Step 5: 기능별로 나눠 커밋** (Step 1~4를 기능마다 반복: 그 기능의 테스트만 먼저 쓰고, 통과하면 커밋)
  1. `feat(server): 피드 글 도장 찍기와 떼기` (`friendsCanStampAndWriteALine`의 도장 부분, `strangersCannotReact`의 도장, `unknownStampKindIsRefused`)
  2. `feat(server): 피드 글 한 줄 댓글` (댓글 부분, `aCommentIsOneShortLine`)
  3. `feat(server): 내 글 친구에게 숨기기` (`aHiddenPassageIsGoneForFriends`)

---

### Task 3: 반응 알림

**Files:**
- Modify: `notification/Notification.java`, `notification/NotificationService.java`, `feed/FeedService.java`
- Test: `FeedFlowTests`

**Interfaces:**
- Produces:
  - `NotificationService.Kind`에 `PASSAGE_STAMPED`, `PASSAGE_COMMENTED` 추가.
  - `Notification`에 `@Column(name="passage_id") Long passageId` 와 이를 받는 생성자 인자.
  - `NotificationService.passageStamped(String to, String from, long passageId, String isbn13)`, `passageCommented(String to, String from, long passageId, String isbn13)`.
  - `NotificationService.View`에 마지막 컴포넌트 `Long passageId` 추가 (기존 알림은 null).
- 규칙: 내 글에 내 반응은 알림 없음. 도장 종류 변경은 새 알림 없음 (새로 찍을 때만). 도장을 떼도 기존 알림 유지. 댓글은 매번 알림.

- [ ] **Step 1: 실패하는 테스트**

```java
@Test void reactionsTellTheWriterOnce() {
    // b가 a의 글에 WOW → LAUGH → 댓글 1개, a 본인이 자기 글에 도장
    // a의 /api/notifications 중 PASSAGE_* 는 정확히 [PASSAGE_COMMENTED, PASSAGE_STAMPED] (최신 먼저)
    // 각 항목 from.handle == "fb3", passageId == p, book.title 비어 있지 않음
}
```

- [ ] **Step 2: 실패 확인** → kinds 없음.
- [ ] **Step 3: 구현.** `FeedService.stamp`가 새 도장일 때만, 작성자 != viewer일 때 `passageStamped` 호출.
- [ ] **Step 4: 통과 확인**: `FeedFlowTests`와 `SwapFlowTests`, `FriendFlowTests` → PASS.
- [ ] **Step 5: 커밋**: `git commit -m "feat(server): 도장과 댓글 알림"`

---

### Task 4: 날짜별 피드, 달력, 최근 페이지 (보기 규칙 B)

**Files:**
- Modify: `feed/FeedService.java`, `feed/FeedController.java`
- Test: `FeedFlowTests`, `FeedDayTests`

**Interfaces:**
- Produces:
  - `FeedService.ZONE = ZoneId.of("Asia/Seoul")`, `static LocalDate dayOf(Instant)`.
  - 응답 레코드 (JSON 필드명은 spec 5-5 그대로): `Page(LocalDate date, LocalDate newer, LocalDate older, List<Member> members, List<Entry> entries)`, `Member(String handle, String name, boolean wrote)`, `Entry(long passageId, Person author, Book book, Integer page, String text, boolean hasClip, boolean hidden, Instant createdAt, List<StampCount> stamps, List<Comment> comments)`, `Person(String handle, String name)`, `Book(String isbn13, String title)`, `StampCount(Stamp kind, int count, boolean mine)`, `Comment(Person author, String text, Instant createdAt)`, `Day(LocalDate date, int count)`.
  - `GET /api/feed?date=YYYY-MM-DD` (빼면 오늘), `GET /api/feed/days?month=YYYY-MM` → `List<Day>`, `GET /api/feed/recent?limit=4` → `List<Day>` (최신 날 먼저, limit 1~10).
- 계산 규칙:
  - 작성자 집합 `{viewer} ∪ friendIds(viewer)`, 그중 `canSee`인 글만.
  - 도장, 댓글은 쓴 사람이 `{viewer} ∪ friendIds(viewer) ∪ {글 작성자}`일 때만. `StampCount`는 걸러진 것만 세고 kind 순서는 enum 순서, count 0은 뺌. 댓글은 오래된 것이 위.
  - `older` = 보이는 글이 있는 가장 가까운 이전 날, 없으면 null. `newer` = 보이는 글이 있는 가장 가까운 다음 날, 없으면 (date < 오늘이면 오늘, 아니면 null). 미래 date는 400.
  - `members` = viewer 먼저, 이어서 친구 (친구 된 순서). `wrote` = 그날 보이는 글이 있는지.
  - 앞뒤 날 찾기는 그 사람들의 글을 최근 400일 범위로 한 번 읽어 메모리에서 계산 (YAGNI: 별도 쿼리 최적화 없음).

- [ ] **Step 1: 실패하는 테스트**

```java
// FeedDayTests
@Test void dayOfUsesSeoulTime() {
    assertThat(FeedService.dayOf(Instant.parse("2026-12-01T15:30:00Z"))).isEqualTo(LocalDate.of(2026, 12, 2));
    assertThat(FeedService.dayOf(Instant.parse("2026-12-01T14:59:59Z"))).isEqualTo(LocalDate.of(2026, 12, 1));
}
// FeedFlowTests: 친구 셋 시나리오. a-b 친구, a-c 친구, b-c 친구 아님.
@Test void ruleBShowsOnlyWhatTheViewerShares() {
    // c가 쓴 글 p에 b... (b는 c의 글을 못 봄) → b의 stamp 404
    // a의 글 p에 b, c가 각각 댓글 → a는 둘 다 봄, b는 자기 것만 + (c 것 안 보임), c는 자기 것만
    // stamps count도 같은 규칙: a 화면 WOW 2, b 화면 WOW 1 (mine=true)
}
@Test void hiddenEntriesShowOnlyToTheirWriter() {
    // a가 숨김 → a의 피드에는 hidden=true로 있음, b의 피드 entries 비어 있고 members[a].wrote=false, days 수에서 빠짐
}
@Test void endedFriendshipHidesTheirEntriesAndReactions() {
    // a-b 친구, b가 a 글에 댓글 → a가 b와 친구 끊기 → a 피드에 b 글 없음, a 글의 b 댓글 없음
}
@Test void todayAlwaysHasAPage() {
    // 친구도 글도 없는 사용자 GET /api/feed → 200, entries=[], newer=null, older=null, members=[나]
}
@Test void aCommentIsStoredAsOneLine() { /* Task 2의 "한\n줄" 댓글이 "한 줄"로 나옴 */ }
@Test void futureDateIsRefused() { /* 내일 날짜 → 400 */ }
```

글을 과거 날짜로 만들 수 없으므로 `older`/`newer` 건너뛰기는 `FeedService`의 순수 함수 `static LocalDate nearestBefore(NavigableSet<LocalDate> days, LocalDate date)`, `nearestAfter(..., LocalDate today)`로 빼서 `FeedDayTests`에서 검사한다: `{11/28, 11/30}`에서 12/1 이전 → 11/30, 11/30 이전 → 11/28, 11/28 이후(오늘 12/1) → 11/30, 11/30 이후 → 12/1(오늘).

- [ ] **Step 2: 실패 확인.**
- [ ] **Step 3: 구현.**
- [ ] **Step 4: 통과 확인**: `./gradlew test` 전체 → PASS.
- [ ] **Step 5: 커밋**: `git commit -m "feat(server): 날짜별 피드, 달력, 최근 페이지"`

---

### Task 5: 사진 조각 (서버 자르기)

**Files:**
- Create: `passage/PassageClips.java`
- Modify: `passage/PassageController.java`, `feed/FeedController.java`
- Test: `backend/src/test/java/archivefever/server/passage/PassageClipTests.java`

**Interfaces:**
- Produces:
  - `PassageController.NewPassage(Integer page, String text, String photo, List<Box> lines)`, `record Box(double x, double y, double w, double h)` (사진 대비 0~1).
  - `PassageClips` (`@Component`, `@Value("${archivefever.data-dir}")`): `boolean save(long passageId, String base64Jpeg, List<Box> lines)`, `Optional<byte[]> read(long passageId)`, `@EventListener on(PassagesRemoved)` 파일 삭제.
  - `GET /api/feed/passages/{id}/clip` → `image/jpeg`, `canSee` 아니거나 파일 없으면 404.
- 자르기 규칙 (spec이 "위아래 여유 조금"이라 정한 것을 숫자로): 상자들의 합집합을 [0,1]로 자르고, 위아래 사진 높이의 3%, 좌우 1.5% 여유, 다시 사진 안으로 자름. 결과가 가로나 세로 8px 미만이면 실패. 가로 최대 1080px로 줄이고 JPEG 품질 0.85 (`ImageWriteParam`). 저장 성공 시 `Passage.clipped("{id}.jpg")`.
- 컨트롤러: `passages.add(...)` 후 `photo != null`이면 `clips.save` 를 try/catch로 감싸 실패해도 201. 응답 `PassageView`는 그대로.
- 이 Task에서 정한 것: 폰은 원본 카메라 JPEG를 보낸다 (spec 5-4의 "1600px로 줄여서"는 Flutter에 이미지 인코더가 없어 서버로 옮김). 서버가 `ImageIO.read` 후 처리. 15MB 넘는 본문은 거절되므로 Task 10에서 6MB 초과 사진은 보내지 않는다.

- [ ] **Step 1: 실패하는 테스트** (`TestPhotos`에 있는 사진 생성 도우미를 재사용하거나 `BufferedImage` 800x600을 그려 JPEG base64로)

```java
@Test void aPickedLineBecomesAClip() {
    // POST passages {text, photo, lines:[{x:.1,y:.5,w:.8,h:.05}]} → 201
    // 작성자 GET /api/feed/passages/{id}/clip → 200, image/jpeg, ImageIO.read 결과 width 640(=0.83*800 근처, 1080 이하), height < 600*0.2
    // GET /api/feed 의 entry.hasClip == true
}
@Test void aBadPhotoStillSavesThePassage() {
    // photo 없음 / "%%%" / lines [] / lines [{x:2,y:2,w:1,h:1}] → 각각 201, clip 404, hasClip false
}
@Test void clipFollowsVisibility() {
    // 친구 200, 남 404, 숨기면 친구 404
}
@Test void deletingThePassageDeletesTheClip() { /* DELETE passage 후 data-dir/passages/{id}.jpg 없음 */ }
```

- [ ] **Step 2: 실패 확인.**
- [ ] **Step 3: 구현.**
- [ ] **Step 4: 통과 확인**: `./gradlew test` → PASS.
- [ ] **Step 5: 커밋**: `git commit -m "feat(server): 고른 줄 사진 조각 자르기와 제공"`

---

### Task 6: Swing 모델, Social, ServerSocial, DemoSocial, 알림 문구

**Files:**
- Create: `src/archivefever/model/DiaryPage.java`
- Modify: `src/archivefever/model/Notice.java`, `src/archivefever/social/Social.java`, `ServerSocial.java`, `src/archivefever/mock/DemoSocial.java`
- Test: `src/FeedSmokeTest.java` (이 Task에서는 데이터 확인 부분만)

**Interfaces:**
- Produces (모두 `archivefever.model`, public):
  - `enum Stamp {INK_HEART, WOW, LAUGH, TEARS, ANGRY}`
  - `record DiaryPage(LocalDate date, LocalDate newer, LocalDate older, List<DiaryMember> members, List<DiaryEntry> entries)`
  - `record DiaryMember(String handle, String name, boolean wrote)`
  - `record DiaryEntry(long passageId, String authorHandle, String authorName, boolean mine, String bookTitle, Integer page, String text, boolean hasClip, boolean hidden, Instant createdAt, List<StampCount> stamps, List<DiaryComment> comments)`; `Stamp myStamp()` (mine=true인 kind, 없으면 null).
  - `record StampCount(Stamp kind, int count, boolean mine)`, `record DiaryComment(String authorHandle, String text, Instant createdAt)`, `record DiaryDay(LocalDate date, int count)`.
  - `Social`에 추가: `DiaryPage feed(LocalDate date)` (null이면 오늘), `List<DiaryDay> feedDays(YearMonth month)`, `List<DiaryDay> recentPages()`, `BufferedImage clip(long passageId)`, `void stamp(long passageId, Stamp kind)`, `void unstamp(long passageId)`, `void comment(long passageId, String text)`, `void setHidden(long passageId, boolean hidden)`. 모두 `throws IOException`.
  - `DiaryEntry.mine`은 ServerSocial이 `author.handle == 첫 member.handle`(viewer가 members 맨 앞)로 채운다.
  - `Notice.Kind`에 `PASSAGE_STAMPED`, `PASSAGE_COMMENTED`; `message()`는 `" stamped your sentence."`, `" wrote a line on your sentence."`.
  - `ServerSocial.reason`에 `"PASSAGE_NOT_FOUND"->"this sentence is not shared"`, `"INVALID_COMMENT"->"one line, up to 60 letters"`.
  - `ServerSocial.clip`은 `client.getBytes` + `ImageIO.read`, passageId별로 `pictures` 캐시 재사용.
  - `DemoSocial`: 오늘 2개 (Figma 접힌 화면과 같은 yeyeon 『이방인』 사진 있음 + 댓글 2개, gwanjun 『아카이브 열병』 사진 없음), 11/30에 1개, 11/28에 1개, 내 글(sujin) 1개 숨김 상태. 데모 사진은 `images/social/cover-stranger.png`를 조각으로 사용. 쓰기 메서드는 메모리에서 반영, `failNextRequest()` 존중.

- [ ] **Step 1: 실패하는 스모크 작성** (`FeedSmokeTest.main`, 실패 시 `throw new AssertionError(...)`, 끝에 `System.exit(0)`)

```java
DemoSocial demo = new DemoSocial(0, DemoBooks.spines());
DiaryPage today = demo.feed(null);
check(today.entries().size() >= 2, "demo today has entries");
check(today.newer() == null && today.older() != null, "today links only to the past");
check(demo.feed(today.older()).newer().equals(today.date()), "older page links back");
long first = today.entries().get(0).passageId();
demo.stamp(first, Stamp.WOW);
check(demo.feed(null).entries().get(0).myStamp() == Stamp.WOW, "stamp shows as mine");
check(new Notice("1", Notice.Kind.PASSAGE_STAMPED, "a", "@a", "", null, Notice.State.NONE).message().equals(" stamped your sentence."), "notice copy");
```

`DemoBooks.spines()`가 이름이 다르면 `DemoBooks`의 실제 공개 메서드를 쓴다.

- [ ] **Step 2: 실패 확인**: 스모크 명령 → 컴파일 실패.
- [ ] **Step 3: 구현.**
- [ ] **Step 4: 통과 확인**: 스모크 명령 → 종료 코드 0. `cd backend && ./gradlew compileSwing` → BUILD SUCCESSFUL.
- [ ] **Step 5: 나눠 커밋**
  1. `feat(client): 피드 모델과 Social 피드 메서드, 데모 데이터` (모델, Social, DemoSocial, 스모크)
  2. `feat(client): 서버 피드 API 연결` (ServerSocial)
  3. `feat(client): 도장과 댓글 알림 문구` (Notice)

---

### Task 7: 바인더 한 장 화면 (DiaryPanel 읽기 전용)

**Files:**
- Create: `src/archivefever/ui/components/BinderPage.java`, `src/archivefever/ui/screens/DiaryPanel.java`
- Create: `src/resources/images/social/binder.png`, `stamp-*.png` 5개
- Modify: `src/archivefever/ui/screens/FriendPanel.java`
- Test: `src/FeedSmokeTest.java`

**Interfaces:**
- Consumes: Task 6 모델과 `Social`.
- Produces:
  - `BinderPage extends JComponent`: 바인더 사진 3분할 그리기 (사진 y 0~800 / 800~900 늘림 / 900~1440, 화면 영역 x4 y116 404x596 기준), `JComponent sheet()` 속지 영역 (바인더 안 x90 y20, 304x560), 세로 스크롤은 마우스 휠과 드래그.
  - `DiaryPanel(Social social, Runnable openFriends, Runnable findFriend)`, `void show(LocalDate date)` (null=오늘), `LocalDate shownDate()`.
  - `FriendPanel`: `View`에 `DIARY` 추가, `reload()`가 DIARY를 연다. 흉상 줄 오른쪽 끝의 `friends ›` 링크(typewriter 15, 잉크색, 접근성 이름 "친구 목록")와 흉상 줄 클릭 → 기존 LIST, LIST의 back → DIARY.
- 배치 (Figma `friend(접힘 - 한 장)` 412x917 기준): "Our Diary" (20,40) typewriter 26; 멤버 흉상 30px, 24px 간격, (20,76), 그날 쓴 사람은 잉크 테두리 2px `#211B17`; 날짜 `EEE, MMM d` (Locale.ENGLISH) 오른쪽 끝 x392 y50 typewriter 15, 그 왼쪽 달력 아이콘 16px (클릭은 Task 9); 아래 날짜 링크 y736: 더 최근 날 `‹ Dec 1` 왼쪽 x20, 더 지난 날 `Nov 30 ›` 오른쪽 끝 x392, typewriter 13.
- 글 한 개: 작성자 줄(흉상 25px, `handle · 『title』 · 12m ago`, 시간은 1시간 미만 `Nm ago`, 하루 안 `Nh ago`, 그 외 `h:mm a`) → 카드 (`hasClip`이면 사진 조각 + 마스킹 테이프, 아니면 흐린 종이 + 형광펜 글, `AppFonts.body`) → 도장 줄 (38px 도장 PNG + `×N`, 그 뒤 `+ stamp`) → 댓글 (`handle: text`, 왼쪽 세로 줄) → `+ write a line`. 글 사이 점선.
- 빈 화면: 친구 없음 → "Just you for now." + `find a friend` (FIND로), 친구 있고 오늘 글 없음 → "No notes yet today." + `archive a sentence` (서재 화면으로; FriendPanel에 넘겨받은 Runnable 사용, 없으면 숨김).
- 서버 호출은 기존 `request(...)` 패턴으로 이벤트 스레드 밖에서, 실패 시 짧은 영어 문구.
- 리소스: Figma 파일 `S0U3HIGaa87HPi8oUiJaSm`에서 내보낸다. 바인더 사진은 노드 `528:2030`의 이미지 채우기 원본(1080x1440), 도장 5개는 `friend(도장 찍기)` 화면의 도장 트레이 각 도장 프레임을 2배 PNG로.

- [ ] **Step 1: 실패하는 스모크 추가** (`SocialFlowSmokeTest`의 `named`, `hasText`, `edt` 도우미 복사)

```java
// DemoSocial로 AppShell 띄우고 friend 화면 열기
check(hasText(frame, "Our Diary"), "diary is the friend home");
check(hasText(frame, "Nov 30 ›"), "older link shown");
click(named(frame, "친구 목록"));
check(hasText(frame, "find more...."), "friends link opens the friend list");
click(named(frame, "뒤로")); // FriendPanel의 기존 back 버튼 접근성 이름을 확인해 맞춘다
check(hasText(frame, "Our Diary"), "back returns to the diary");
click(named(frame, "이전 날짜"));                // 접근성 이름: 이전 날짜 / 다음 날짜 / 달력 / 친구 목록
check(hasText(frame, "‹ " + todayLabel), "newer link after going back");
// 친구 0명 DemoSocial 변형 → "Just you for now."
```

- [ ] **Step 2: 실패 확인.**
- [ ] **Step 3: 구현.** 화면 스크린샷을 Figma 화면과 나란히 보고 위치를 맞춘다 (`frame` 을 `BufferedImage`로 그려 `build/smoke/diary.png`에 저장하는 줄을 스모크에 둔다).
- [ ] **Step 4: 통과 확인**: 스모크 → 0, `compileSwing` → 성공.
- [ ] **Step 5: 커밋**: `git commit -m "feat(client): 바인더 한 장 친구 소식 피드 화면"`

---

### Task 8: 도장 찍기, 한 줄 쓰기, 숨기기

**Files:**
- Create: `src/archivefever/ui/components/StampTray.java`
- Modify: `src/archivefever/ui/screens/DiaryPanel.java`
- Test: `src/FeedSmokeTest.java`

**Interfaces:**
- Produces: `StampTray(Consumer<Stamp> chosen, Runnable removed)`, `void open(Point at, Stamp current)` (Figma `friend(도장 찍기)` 배치; 현재 도장이 있으면 "remove" 표시).
- 동작:
  - `+ stamp` 또는 내 도장 클릭 → 트레이. 고르면 `social.stamp`, remove면 `social.unstamp`, 끝나면 그 날 다시 불러오기.
  - `+ write a line` → 그 자리에 `JTextField` (Figma `friend(한 줄 쓰기)`), `AppFonts.body(13)`, 오른쪽 `(60)` 남은 글자 수, 60자에서 입력 막기, Enter → `social.comment`, Esc → 취소. 성공 시 새로고침, 실패 시 문구 보여 주고 입력 유지.
  - 내 글: 도장 줄 오른쪽 끝에 `hide` (공유 중) 또는 `Hidden from friends` + `share` (숨김). 숨김이면 카드, 도장, `+ stamp` 불투명도 0.38, `+ write a line`은 그대로. 누르면 화면을 먼저 바꾸고 `social.setHidden`, 실패하면 되돌리고 문구.

- [ ] **Step 1: 실패하는 스모크 추가**

```java
click(named(frame, "도장 찍기 0"));   // 첫 글의 + stamp
click(named(frame, "WOW"));
check(demo.feed(null).entries().get(0).myStamp() == Stamp.WOW, "tray stamps");
click(named(frame, "한 줄 쓰기 0")); type("좋다"); key(ENTER);
check(lastComment(demo).equals("좋다"), "line posted");
click(named(frame, "숨기기 내 글"));
check(demo.feed(null).entries().stream().filter(DiaryEntry::mine).allMatch(DiaryEntry::hidden), "hidden");
check(hasText(frame, "Hidden from friends"), "hidden label shown");
demo.failNextRequest(); click(named(frame, "공유하기 내 글"));
check(hasText(frame, "Hidden from friends"), "failed share rolls back");
```

- [ ] **Step 2: 실패 확인.** - [ ] **Step 3: 구현.** - [ ] **Step 4: 통과 확인** (스모크 0, compileSwing 성공).
- [ ] **Step 5: 기능별로 나눠 커밋** (도장 → 한 줄 → 숨기기 순서로 하나씩 구현하고 그 스모크가 통과할 때마다)
  1. `feat(client): 도장 트레이로 도장 찍기`
  2. `feat(client): 한 줄 쓰기`
  3. `feat(client): 내 글 숨기기와 다시 공유`

---

### Task 9: 달력과 Recent pages

**Files:**
- Create: `src/archivefever/ui/components/DiaryCalendar.java`
- Modify: `src/archivefever/ui/screens/DiaryPanel.java`
- Test: `src/FeedSmokeTest.java`

**Interfaces:**
- Produces: `DiaryCalendar(Consumer<LocalDate> picked)`, `void open(YearMonth month, List<DiaryDay> days, List<DiaryDay> recent, LocalDate today)`; 이전/다음 달 버튼은 `feedDays`를 다시 불러 `open` 호출 (다음 달은 이번 달까지만).
- Figma `friend(지난 기록 - 달력)` 기준: 글 있는 날 진하게 + 빨간 점(글 수, 최대 3개), 없는 날 흐리게(누를 수 없음), 미래 누를 수 없음, 아래 `Recent pages` 목록 (`Nov 30 · 2 notes`). 날짜 텍스트나 달력 아이콘을 누르면 열린다.

- [ ] **Step 1: 스모크 추가**: 달력 열기 → 11/28 누르기 → 머리말 날짜가 `Sat, Nov 28`; 빈 날(11/29)은 눌러도 그대로; Recent pages 첫 줄 누르면 그 날.
- [ ] **Step 2~4:** 실패 확인, 구현, 통과 확인.
- [ ] **Step 5: 커밋**: `git commit -m "feat(client): 피드 달력과 최근 페이지"`

---

### Task 10: Flutter에서 사진과 고른 줄 보내기

> **2026-12-01: 하지 않기로 함.** 폰은 지금처럼 글만 보내고, 피드 카드는 사진 없는 카드로만 나온다. 서버의 사진 자르기(Task 5)는 그대로 두어, 나중에 폰에서 `photo`와 `lines`만 보내면 바로 쓸 수 있다.

> 시작 전에 팀원에게 `shell_screen.dart`를 고친다고 알린다.

**Files:**
- Modify: `mobile/lib/screens/shell_screen.dart`

**Interfaces:**
- Consumes: Task 5의 `photo`(base64), `lines`([{x,y,w,h}] 0~1).
- 변경:
  - `_PageReview`에 `Uint8List? bytes`. 사진 파일을 읽을 때(현재 `decodeImageFromList(await file.readAsBytes())`) 같은 바이트를 `review.bytes`에 보관. 파일 삭제는 그대로 둬도 된다 (메모리에 있으므로). spec 5-4의 "저장할 때까지 갖고 있기"를 이 방식으로 채운다.
  - `_saveThroughPage`의 passage JSON에 `photo: base64Encode(bytes)`와 `lines: picked.map((i) => box(lines[i].box))`를 더한다. `box`는 `review.photo!.width/height`로 나눈 비율, 소수 4자리.
  - `bytes`가 없거나 6MB 넘으면 `photo`, `lines`를 빼고 보낸다 (지금처럼 글만).
  - `host.js`의 `postPassage`는 받은 객체를 그대로 `JSON.stringify` 하므로 바꾸지 않는다.
- [ ] **Step 1:** `cd mobile && flutter analyze` → 변경 전 경고 수 기록.
- [ ] **Step 2:** 구현.
- [ ] **Step 3:** `flutter analyze` → 새 경고 없음. 실기기에서 문장 한 줄 골라 저장 → 데스크톱 피드에서 같은 줄 사진 조각이 보이는지 확인. 기기가 없으면 이 확인을 남은 일로 보고.
- [ ] **Step 4: 커밋**: `git commit -m "feat(mobile): 문장 저장 시 사진과 고른 줄 함께 보내기"`

---

### Task 11 (여유 있으면): 휘는 책장 넘기기

**Files:**
- Create: `src/archivefever/ui/components/PageTurn.java`
- Modify: `DiaryPanel.java`

**Interfaces:**
- `PageTurn(JComponent page, Consumer<Integer> settled)`: 드래그 입력과 16ms 정착 타이머는 `BookSwapPanel`의 스와이프 코드를 옮겨 온다. 진행도 t(0~1)에서 넘기는 장을 세로 띠 N개(9)로 그려, 띠 i의 각도 = `t·180° · (0.6 + 0.4·i/N)`, 가로 폭 × `|cos|`, 위아래 1+0.04·sin 만큼 늘림, 명암은 각도에 비례. 축은 링 구멍 바로 오른쪽 (속지 x=90). 오른쪽 끝을 왼쪽으로 끌면 `older`(다음 장), 반대는 `newer`(이전 장). 해당 방향 날이 없으면 끌리지 않음. 넘기는 장은 머리말(제목, 흉상 줄, `friends ›`, 날짜)과 아래 날짜 링크(`‹ Dec 1`, `Nov 30 ›`)보다 위에 그린다 (DiaryPanel의 맨 위 층, 하단 메뉴만 그 위). Figma `뒤로/앞으로 넘기기` 화면과 같은 순서.
- 스모크: 왼쪽으로 끌기 → 날짜가 `older`로 바뀜, 오늘에서 오른쪽으로 끌기 → 그대로.
- 커밋: `feat(client): 휘는 책장 넘기기`

### Task 12 (여유 있으면): 폴드 펼침 양면

- `DiaryPanel` 폭이 700px 이상이면 왼쪽 장 = 선택 날, 오른쪽 장 = `older` 날 (Figma `friend(펼침 - 폴드 양면)`). 넘기기는 두 장 단위.
- 스모크: 창 폭 824로 열면 두 날짜 머리말이 다 보임.
- 커밋: `feat(client): 폴드 양면 피드`

---

## 마무리

- [ ] `cd backend && ./gradlew test` 전체 PASS, `compileSwing` 성공, `FeedSmokeTest`, `SocialFlowSmokeTest` 둘 다 0으로 종료.
- [ ] `git push -u origin sujin` 후 main으로 PR (사용자 확인 후).
