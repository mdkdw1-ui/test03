# test03 — 오라클 서버확인

오라클 클라우드 서버(`oravm1`)의 상태를 안드로이드에서 한눈에 보는 대시보드 앱 (v1.15).

## 주요 기능 (v1.15)
- **실시간 리소스 계기판**: CPU·메모리·디스크 프로그레스 바 + 임계치(75% 주의 / 90% 위험) 색상, 스파크라인 추이 그래프
- **네트워크 트래픽**: 초당 수신/송신 속도(↓/↑)와 누적 전송량, 이중 스파크라인 그래프 (서버가 누적 바이트만 줘도 앱이 차이로 계산)
- **상세 지표**: CPU 코어 수, 로드 애버리지(1/5/15분), RAM/디스크 용량, 스왑 사용률
- **서비스·Docker·포트·엔드포인트 점검**: systemd 서비스 상태(실패 우선), Docker 컨테이너, 열린 포트, `/translate`·`/resolve` 등 로컬 엔드포인트 응답 점검
- **원격 재시작(지원 시)**: 서버 스크립트가 허용 목록(`RESTART_SERVICES`, `RESTART_DOCKER`)으로 광고한 서비스/컨테이너만 확인 대화상자 뒤 POST `/action` 으로 재시작
- **자동 주기 폴링**: 15초 / 30초 / 60초 선택(저장됨), 중복 요청 방지, 화면이 보일 때만 동작
- **로컬 알림**: 오프라인 전이, 복구, 과부하(90% 이상, 10분 쿨다운) 로컬 알림 + 알림 칩 온/오프
- **체크 히스토리**: 서버별 최대 150표본(가동률·평균/최대 응답·최근 장애 구간·응답/리소스 추이 그래프)
- **로그 뷰어**: 전체/인스턴스/최근 필터, 검색어 필터, 표시 로그 복사
- **다크 네이비 글래스 UI**: 상태별 그라디언트 스트립·배지(에메랄드/앰버/레드), 입체 카드 그림자, 패널형 계기판
- **v2 서버 스크립트 설치 안내**: 앱 안에서 안내·스크립트 복사 (기존 v1 스크립트 응답도 그대로 호환)

## 구조
- `ServerApi` — HTTP 상태 조회(`GET /status`, `X-Status-Token`)·원격 동작(`POST /action`), JSON 파싱(v1/v2)
- `StatusLogic` — 임계치·표기·로그 정리/필터·요약 등 순수 로직
- `HistoryModel` / `HistoryStore` — 히스토리 직렬화·통계·장애 구간·속도 계산, SharedPreferences 저장
- `AlertPolicy` — 오프라인/복구/과부하 알림 정책(쿨다운)
- `SparklineView` — Canvas 기반 경량 스파크라인 뷰
- `MainActivity`, `ServerAdapter` — 대시보드·자동 폴링·알림·카드 렌더링
- `LogViewerDialog`, `HistoryDialog`, `SetupGuideActivity`, `ServerEditActivity`

## 빌드·검증
- `gradle assembleDebug` 실행 시 `testDebugUnitTest` 가 함께 실행됩니다 (단위 테스트 42+개).
- CI: `.github/workflows/android.yml` (변경하지 않음), 산출물 `app/build/outputs/apk/debug/app-debug.apk`.
