# PlanLog — 위시빈 스타일 데일리 여행 계획 & Google Maps 연동 앱

일차별(Day 1, Day 2, ...)로 여행 일정을 타임라인으로 설계하고, 인터랙티브 지도와 **Google Maps** 길찾기·장소 공유 연동을 한 번에 사용할 수 있는 Android 여행 플래너 앱입니다.

## 주요 기능

- **위시빈 스타일 데일리 타임라인**: 일차별 컬러 배지, 시간·카테고리·예상 경비·메모·완료 체크, 스팟 간 이동 거리·예상 시간 계산, 순서 변경을 지원합니다.
- **인터랙티브 동선 지도 & Google Maps 연동**:
  - 일차별/전체 동선 지도를 앱 내에서 바로 확인하고 지도 탭으로 핀을 찍어 장소를 추가할 수 있습니다.
  - 개별 장소 **[구글맵]**, 구간별 **[구글맵 길찾기]**, 일차 전체 **[구글맵 전체 경로]** 실행을 지원합니다.
  - Google Maps 앱에서 장소를 **공유 → PlanLog**로 보내면 좌표와 장소명을 자동 파싱해 일정에 바로 추가할 수 있습니다.
- **통합 장소 검색 & AI 여행 일정 생성**:
  - 한국관광공사 Open API(`KorService2`) + OpenStreetMap Nominatim + 기기 `Geocoder` 통합 검색을 지원합니다.
  - Gemini AI로 목적지·일수·테마를 입력하면 일차별 동선과 준비물 체크리스트를 자동으로 생성할 수 있습니다.
- **원터치 인앱 업데이터**: GitHub Releases(`latest`)와 연동되어 새 빌드가 배포되면 기존 여행 데이터를 유지한 채 앱 내에서 바로 APK를 내려받아 덮어쓰기 업데이트할 수 있습니다.
- **PC ↔ 폰 실시간 연동**:
  - **GitHub 비공개 저장소(`kkubunge/PlanLog-Data`)**를 동기화 저장소로 사용하여 `trips/{tripId}.json` 단위로 폰(Android)과 PC 웹(`https://kkubunge.github.io/PlanLog/`) 간 일정을 양방향 동기화합니다.
  - `planlog://setup?data=...` 빠른 연결 코드 및 PC 웹 원클릭 북마크를 지원합니다.

## 자동 빌드 및 APK 다운로드

`main` 브랜치에 푸시되면 GitHub Actions([android-build.yml](.github/workflows/android-build.yml))가 단위 테스트 및 디버그 APK 빌드를 수행하고, 최신 APK(`PlanLog-debug.apk`)와 `version.json`을 `latest` 릴리스에 자동 업로드합니다.
