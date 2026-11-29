# NBA GM

개인 PC에서 혼자 플레이하는 농구 구단 운영 게임입니다. 2018–19부터 2021–22까지 팀당 정규시즌 43경기와 플레이오프를 진행합니다. 세 번의 오프시즌을 거쳐 2021–22 파이널을 마치면 최종 결과 화면이 열립니다. 기존 카탈로그·경기·트레이드·FA·드래프트·저장 기능을 사용합니다.

## Windows PowerShell에서 실행

Windows에서는 IntelliJ IDEA의 PowerShell 터미널에서 실행합니다. 실행 스크립트가 설치된 Java 24 JDK를 찾고, Gradle Wrapper가 첫 빌드에 필요한 Gradle 8.14.5와 의존성을 내려받습니다. React 화면은 같은 빌드에서 준비해 Spring Boot JAR에 넣습니다.

| 프로그램 | 설치 확인 | 공식 설치 안내 |
| --- | --- | --- |
| Git for Windows | `git --version` | [Git](https://git-scm.com/download/win) |
| IntelliJ IDEA | 시작 메뉴에서 앱 실행 | [JetBrains](https://www.jetbrains.com/idea/download/) |
| Java 24 JDK | `java -version` | [Eclipse Adoptium](https://adoptium.net/temurin/releases/?version=24) |
| Node.js 22.12 이상 및 npm | `node --version`, `npm.cmd --version` | [Node.js](https://nodejs.org/ko/download) |
| Python 3.10 이상 | `py -3 --version` | [Python](https://www.python.org/downloads/windows/) |
| Docker Desktop | `docker --version`과 `docker compose version` | [Docker](https://docs.docker.com/desktop/setup/install/windows-install/) |

1. Windows 시작 메뉴에서 **Docker Desktop**을 열고 엔진이 실행될 때까지 기다립니다. `docker info --format '{{.ServerVersion}}'`로 엔진에 연결되는지 확인합니다.
2. 처음 받는 경우 프로젝트를 저장할 폴더의 PowerShell에서 다음 명령을 실행합니다. 이미 받은 저장소는 기존 `NBA` 폴더를 사용합니다.

   ```powershell
   git clone https://github.com/6heang-maker/NBA.git
   ```

3. IntelliJ에서 **File → Open**으로 `NBA` 폴더를 엽니다. 기존 프로젝트에 Gradle이 연결되지 않으면 Gradle 도구 창의 **Link Gradle Project**에서 `build.gradle`을 선택합니다. **Settings → Build, Execution, Deployment → Build Tools → Gradle**에서 Gradle 배포판은 **Wrapper**, Gradle JVM은 **Java 24**를 선택합니다. 설치된 JDK가 목록에 없으면 JDK 선택 창에서 해당 설치 폴더를 지정합니다.
4. IntelliJ의 **Terminal**(`Alt+F12`)에서 프로젝트 폴더의 PowerShell을 열고 다음 명령을 실행합니다.

   ```powershell
   .\run.ps1 -Mode Real
   ```

카탈로그가 없는 새 프로필은 역사 자료에서 907명 카탈로그를 생성합니다. 실행 스크립트는 `gradlew.bat`으로 `build/libs/nba-gm-0.1.0.jar`를 빌드하고 MariaDB와 게임 서버를 시작합니다. 첫 빌드에는 npm 의존성을 내려받습니다. 이후 동일한 의존성과 화면 소스에는 기존 npm 및 Gradle 캐시가 적용됩니다. 터미널에 서버 시작이 표시되면 `http://localhost:8080`에서 저장을 선택하거나 **새 게임**을 누릅니다. PowerShell 실행 정책에 걸리면 해당 명령에만 적용되는 `powershell -NoProfile -ExecutionPolicy Bypass -File .\run.ps1 -Mode Real`을 사용합니다.

| 모드 | 시작할 때 읽는 파일 | MariaDB 로컬 포트 · Compose 프로젝트 |
| --- | --- | --- |
| `.\run.ps1 -Mode Demo` | `data/fictional-catalog.json` | `13326` · `nba-local-demo` |
| `.\run.ps1 -Mode Real` | `data/private/real-catalog.json` | `13327` · `nba-local-real` |
| `.\run.ps1 -Mode Real -Profile Final` | `data/private/real-final-catalog.json` | `13327` · `nba-local-real-final` |

모드와 프로필마다 MariaDB 볼륨이 따로 생성됩니다. 앱과 DB는 PC의 `127.0.0.1`에서만 접속할 수 있습니다. 이미 879명 버전으로 저장한 게임을 이어 하려면 기존 프로젝트의 `.local/`과 기존 카탈로그를 보관하고 같은 모드·프로필을 실행하세요. 보강된 데이터로 새 게임을 시작하려면 기존 서버와 DB를 종료한 뒤 `-Profile Final`을 사용합니다. 기존 기본 프로필은 원래 카탈로그로 계속 사용할 수 있습니다.

경기와 운영 변경은 MariaDB에 자동 저장됩니다. 다음에 같은 명령으로 서버를 열고 같은 브라우저의 `http://localhost:8080`에서 **저장된 게임** 목록을 선택합니다. 종료할 때는 Java 터미널에서 `Ctrl+C`를 누른 뒤 다음 명령을 실행합니다. `-Profile Final`로 실행했다면 백업 및 종료 명령에도 붙입니다.

```powershell
.\run.ps1 -Mode Real -Action Backup
.\run.ps1 -Mode Real -Action Stop
```

`Backup`은 `.local/backups/`에 SQL 덤프를 저장하고 `Stop`은 DB 볼륨을 보존합니다. 복원하려면 같은 카탈로그, 프로필의 `.env` 파일, SQL 덤프 및 브라우저의 `nba-gm-save-key`를 보관하세요. 포트가 사용 중이면 실행 중인 Java와 기존 프로필을 종료합니다. 다운로드가 실패하면 터미널의 파일 이름, 출처와 HTTP 오류를 확인한 뒤 다시 실행합니다. 완료된 다운로드는 다시 사용합니다. [저장 키 확인 및 별도 프로필로 복원](docs/local-data.md#저장과-백업)

### GitHub에서 업데이트 받기

게임 서버를 `Ctrl+C`로 종료하고 기존 프로젝트 폴더의 PowerShell에서 실행합니다. 현재 프로필의 카탈로그 파일과 MariaDB 볼륨을 다시 사용합니다. 같은 브라우저의 `http://localhost:8080`으로 접속하면 기존 브라우저 저장 키로 계속할 수 있습니다. `-Profile Final` 등 별도 프로필을 사용했다면 실행 명령에도 같은 값을 붙입니다.

```powershell
git pull --ff-only origin main
if ($LASTEXITCODE -ne 0) { throw 'Git 업데이트가 실패했습니다.' }
.\run.ps1 -Mode Real
```

## 실제 선수 데이터 로컬 가져오기

`run.ps1 -Mode Real`은 카탈로그가 없는 새 프로필에서 SportsDataverse와 FiveThirtyEight의 CC BY 4.0 자료를 내려받습니다. 원본 캐시, 변환 카탈로그와 `real-import-report.json`은 PC의 `data/private/`에 보관합니다. `-Profile Final`을 사용하면 보고서 파일은 `real-final-import-report.json`입니다. 새 프로필에 사용할 확인된 `opening-contracts.csv`, `opening-picks.json`이 있으면 `data/private/`에 둘 수 있습니다. [출처, 개막 로스터 기준, 계약 및 지명권 파일 형식](docs/real-catalog.md)

### Basketball GM 내보내기를 직접 사용할 때

별개 게임에서의 개인용 이용 조건이 확인된 내보내기를 직접 사용할 경우에는 기존 변환기를 실행할 수 있습니다. 아래 절차의 원본과 변환 파일도 `data/private/`에 보관하세요.

1. Basketball GM에서 [Real Players](https://play.basketball-gm.com/new_league/real)를 열고 **Season 2019 (2018–19)** 및 **Preseason**을 선택합니다. 생성한 직후, 경기를 진행하기 전에 **Tools → Export League**를 열어 선수, 구단, 리그 설정, 지명권을 포함한 JSON 또는 JSON.gz를 저장합니다.
2. `opening-rosters.json` 또는 CSV에 2018-10-16 기준으로 확인한 30개 구단의 일반·투웨이 명단을 적용합니다. Preseason 내보내기에 포함된 시즌 중 합류자를 구분하기 위한 단계입니다. 신원·계약·데뷔·지명권을 보완할 수 있는 형식과 자료별 이용 조건은 [실제 데이터 가져오기](docs/local-data.md)에 있습니다.
3. 다음 명령으로 변환·검증합니다. `--reuse-basis`의 안내문은 직접 확인한 근거로 바꾸세요.

```powershell
New-Item -ItemType Directory -Force .\data\private | Out-Null
py -3 .\scripts\convert-bbgm-export.py .\data\private\bbgm-2019.json.gz `
  --source 'Basketball GM Season 2019 Preseason export and opening roster snapshot' `
  --reuse-basis '<직접 확인한 개인용 이용 근거>' `
  --opening-rosters .\data\private\opening-rosters.json `
  --output .\data\private\real-catalog.json --report .\data\private\import-report.json `
  --require-playable
if ($LASTEXITCODE -ne 0) { throw '변환 보고서를 확인하세요.' }
py -3 .\scripts\validate-catalog.py .\data\private\real-catalog.json --require-playable
if ($LASTEXITCODE -ne 0) { throw '카탈로그 검증 실패' }
.\run.ps1 -Mode Real
```

**대체 경로**는 이용 가능한 개막 명단·계약·진입 정보 CSV와 FiveThirtyEight의 CC BY 4.0 RAPTOR 자료를 사용하는 `scripts/convert-nba-facts.py`입니다. Basketball GM 내보내기는 능력치만 RAPTOR 기반으로 바꾸는 옵션도 제공합니다. 보고서에서 `openingDifferences`, `missingDebutProfiles`, `draftCandidates`, `gameOpeningPayrolls`를 확인할 수 있습니다. [파일 형식과 실행 예시](docs/local-data.md)

## Bash에서 직접 실행

Java 24 JDK, Node.js 22.12 이상 및 npm, Docker Compose가 필요합니다. 가상 데이터를 생성하려면 Python 3도 필요합니다.

```bash
read -rsp 'MariaDB password: ' NBA_DB_PASSWORD
printf '\n'
export NBA_DB_PASSWORD NBA_CATALOG_FILE="$PWD/data/fictional-catalog.json"
docker compose up -d --wait
./gradlew bootJar
java -jar build/libs/nba-gm-0.1.0.jar
```

브라우저에서 `http://localhost:8080`을 열면 30개 구단을 볼 수 있습니다. 기존 DB는 `NBA_DB_URL`과 `NBA_DB_USER`를 설정합니다. 로컬 DB 포트를 바꿀 때는 `NBA_DB_PORT`와 JDBC URL의 포트를 함께 변경합니다.

동일한 카탈로그로 재시작해도 데이터는 한 번만 적재됩니다. 다른 카탈로그를 검증할 때는 별도 데이터베이스를 사용하세요. 브라우저는 저장 키를 로컬 저장소에 보관합니다. 해당 브라우저의 저장소를 지우거나 다른 브라우저를 사용하면 이전 저장 목록에 접근하려면 기존 키가 필요합니다.

## 팀 개발 구조

- `frontend/`에 React 화면, Vite 개발 설정, npm 잠금 파일을 둡니다.
- `src/main/java/`와 `src/main/resources/`에 백엔드와 서버 설정을 둡니다. 팀용 모노레포에서도 기존 IntelliJ 프로젝트 경로와 루트 Gradle 명령을 사용할 수 있도록 백엔드는 이 위치에서 관리합니다.
- `docs/`에 시스템 규칙, API 설명과 팀 개발 안내를 둡니다.

루트의 `./gradlew bootJar`가 npm 잠금 파일로 화면을 빌드하고 결과를 JAR에 포함합니다. 빌드된 JAR은 Java로 실행합니다. 화면을 수정할 때는 백엔드가 `127.0.0.1:8080`에서 실행 중인 상태에서 별도 터미널로 개발 서버를 켤 수 있습니다. Vite가 개발 서버의 `/api` 요청을 백엔드에 전달합니다.

```bash
npm --prefix frontend ci
npm --prefix frontend run dev
```

팀 저장소에는 Java 및 React 소스와 의존성 잠금 파일을 공유합니다. `data/private/`, `.local/`, SQL 백업, 환경 파일, 생성된 JAR, `frontend/node_modules/`는 각자의 로컬 환경에서 관리합니다.

## 가상 데이터로 검증

실사용에 쓸 DB와 별도의 DB에서 실행하세요.

```bash
read -rsp 'MariaDB password: ' NBA_DB_PASSWORD
printf '\n'
export NBA_DB_PASSWORD
export NBA_DB_PORT=13306
export NBA_DB_URL=jdbc:mariadb://127.0.0.1:13306/nba_gm
docker compose -p nba-demo up -d --wait
NBA_CATALOG_FILE="$(mktemp)"
export NBA_CATALOG_FILE
python3 scripts/demo-catalog.py --output "$NBA_CATALOG_FILE"
./gradlew bootJar
java -jar build/libs/nba-gm-0.1.0.jar
```

다른 터미널에서 `python3 scripts/smoke-test.py`를 실행하면 30개 구단과 선수 조회, 저장 생성과 접근 분리, 개막 하드캡, 라인업/전술, 경기 기록 정합성, MariaDB 저장과 중복 경기 방지를 검사합니다. 별도 포트를 사용했다면 테스트 스크립트에 서비스 주소를 인자로 전달하세요.

순수 경기 엔진의 반복 경기, 강팀 승률, 개인 능력치 차이, 전술/속도 효과, 평균 득점·야투율, 연장전 테스트는 다음 명령으로 실행합니다.

```bash
./gradlew test
```

Windows PowerShell에서는 `.\gradlew.bat test`를 실행합니다.

가상 카탈로그는 팀당 15명(총 450명), FA 20명, 2019~2021년 드래프트 후보 연도별 90명(총 270명), 2020~2022년 신규 진입 선수 36명으로 구성됩니다. `entryYearBasis=SEASON_END_YEAR`이므로 `entryYear=2020`은 2019–20 시즌을 뜻합니다. 모든 ID, 표시 이름, 출처와 능력치 근거에 가상 데이터임을 명시합니다. 실제 선수 카탈로그도 같은 JSON 규격을 사용하므로 허가와 산정 방식이 확정되면 경기 엔진 변경 없이 교체할 수 있습니다.

## 경기 진행

새 게임은 **시작 구단**을 골라 시작합니다. **라인업 및 전술**에서 선발 5명과 정규시간 합계 240분을 설정하세요. 선발 선수는 연장전을 포함해 한 경기 최대 40분을 뜁니다. **특정 선수 중심**은 출전 시간이 배정된 선수 중에서 핵심 선수를 선택해 저장합니다. 새로 영입한 선수는 0분에서 시작하며 기존 출전 시간은 유지됩니다. 선수가 떠나면 빠진 시간만 자동 보정됩니다.

**경기 진행**에서 다음 정규시즌 경기를 진행하거나 상대 구단을 골라 연습 경기를 할 수 있습니다. **경기 일정**에서 시즌·구단·경기 종류를 선택하면 예정 경기와 접힌 완료 경기 목록을 따로 볼 수 있습니다. 완료 경기의 **박스스코어**에서 쿼터별 점수와 선수 기록을 확인할 수 있습니다. **선수단 관리**에서는 영어와 한국어 이름으로 검색하고 연봉순으로 정렬할 수 있습니다. **더보기**를 누르면 선수의 세부 능력치가 열립니다. 일부 한국어 이름은 음역 표기입니다.

같은 저장, 게임 날짜, 홈/원정 조합은 한 번만 계산됩니다. 재요청하면 새 기록을 만들지 않고 기존 경기와 박스스코어를 반환합니다. 정규시간은 팀당 240분이며 연장 1회마다 25분이 추가됩니다.

## 정규시즌과 플레이오프

새 저장에는 2018-10-16부터 2019-04-10까지 43개 경기일의 정규시즌 일정이 자동 생성됩니다. 같은 컨퍼런스 상대와 홈·원정 각 1회, 다른 컨퍼런스 상대와 1회 경기하여 팀당 43경기, 전체 645경기입니다. 홈 경기는 팀별 21회 또는 22회이며 다음 시즌을 생성할 때 타 컨퍼런스 홈 구장이 반대로 바뀝니다. 2018–19 트레이드 마감일은 2019-02-07로 설정했습니다.

**경기 진행**에서 내 구단의 다음 경기, 하루·일주일·한 달, 트레이드 마감일, 정규시즌 종료까지 진행할 수 있습니다. 해당 날짜까지 경기와 컴퓨터 구단의 거래, FA 경쟁을 날짜 순으로 처리합니다.

시즌 진행 중에는 새 게임과 다른 진행 버튼이 잠깁니다. 다른 탭에서 같은 시간에 저장 요청을 보내면 진행 중이라는 안내를 받고, 앞선 요청이 끝난 뒤 다시 실행할 수 있습니다.

정규시즌이 끝나면 동·서부 상위 8개 팀으로 플레이오프가 생성됩니다. **플레이오프**에서 대진과 시리즈별 승수를 확인하고 경기별, 시리즈별 또는 전체를 진행합니다. 1·2라운드는 3전 2선승, 컨퍼런스 결승은 5전 3선승, NBA 파이널은 7전 4선승입니다. 스킵 시에도 모든 경기와 개인 기록이 저장됩니다. 연습 경기, 정규시즌, 플레이오프 기록은 `MatchType`으로 구분합니다.

## 구단 운영실

게임 저장을 선택하면 왼쪽 **구단 운영** 메뉴에서 운영 화면을 열 수 있습니다.

1. **구단 재정**에서 30개 구단의 연봉과 예약 금액을 확인합니다. 내 구단 선수의 재계약과 방출도 여기서 처리합니다.
2. **트레이드**에서 상대를 고르고 양쪽의 선수와 지명권을 선택합니다. **거래 평가**에서 예상 연봉과 인원 및 거절 사유를 보고 **트레이드 제안**으로 확정합니다.
3. **FA 시장**에서 선수와 희망 연봉을 확인하고 제안합니다. 경쟁 행을 펼치면 모든 제안을 볼 수 있습니다. **경기 진행**에서 날짜를 경쟁 종료일까지 진행하면 결과가 결정됩니다. 구단 인원에 여유가 있어야 신규 제안할 수 있습니다.
4. **구단 재정**의 **거래 기록**에서 사용자·컴퓨터 트레이드와 FA 영입·방출·재계약을 날짜순으로 확인합니다.

4단계 검증은 `python3 scripts/test-market.py http://localhost:8080 --free-agency --season`으로 실행합니다. 독립 테스트 저장을 새로 생성하며 정규시즌 전체를 진행합니다. 운영 규칙, 새 테이블, 백업 및 재시작 검증 절차는 [구단 운영실 설계](docs/front-office.md)에 정리했습니다.

## 드래프트와 다음 시즌

파이널을 마친 뒤 **오프시즌 → 오프시즌 시작**을 누릅니다. 성장·은퇴·계약 처리를 확인하고 **드래프트**에서 로터리를 확정하세요. **내 지명 순서까지**는 사용자가 보유한 지명권에서 멈춥니다. 후보의 실제 NBA 지명, 게임 예상 순위, 게임에서의 결과를 비교해 **지명**을 누르거나 **남은 지명 전체 자동 진행**을 선택할 수 있습니다.

드래프트를 마치면 오프시즌 트레이드, FA와 신인 계약을 진행할 수 있습니다. **다음 시즌 시작**은 컴퓨터 구단의 선수 수와 샐러리캡을 먼저 점검하고 보충합니다. 내 구단에 영입이나 정리가 필요하면 필요한 인원과 남은 샐러리캡을 확인한 뒤 직접 처리하거나 **부족한 선수 자동 영입**을 선택하세요. **개막 준비 자동 완료**에서 내 구단 자동 계약 및 방출을 허용하면 두 작업을 함께 진행합니다. 실제 FA로 최소 인원을 채울 수 없는 경우 생성되는 가상 대체 선수는 이름과 계약 기록에 표시됩니다.

`python3 scripts/test-offseason.py http://localhost:8080`으로 2018–19 종료부터 2019–20 첫 경기까지 검증할 수 있습니다. 샐러리캡 전망, 로터리·선수 성장 공식, API, 업그레이드와 백업 방법은 [오프시즌 설계](docs/offseason.md)에 정리했습니다.

## 네 시즌 완료와 최종 결과

2019년, 2020년, 2021년 드래프트를 거친 뒤 2021–22 파이널을 종료하면 **최종 구단 운영 결과**가 열립니다. 네 시즌의 우승 구단과 내 구단 승률·플레이오프·시즌별 주요 선수, 최종 선수단, 은퇴, 트레이드, 드래프트 및 FA 영입을 조회할 수 있습니다. 리그 선수 기록에서 이전 시즌 및 플레이오프를 선택할 수 있습니다.

검증용 DB에서 `python3 scripts/test-four-seasons.py http://localhost:8080`을 실행하면 정규시즌 2,580경기, 3회 드래프트, 4회 파이널과 최종 저장을 검증합니다. 재시작 검증에는 `--checkpoint <비공개 경로>`로 저장하고 재시작 후 `--resume <비공개 경로>`를 사용하세요. 체크포인트에는 해당 검증용 저장 키가 들어갑니다.

실제 모드의 별도 검증용 DB에서는 `py -3 .\scripts\audit-real-season.py`로 새 게임 두 개를 만들어 능력치 순위·포지션 분포·경기 기록·트레이드·성장을 확인할 수 있습니다. 결과는 `data/private/balance-report.json`에 저장됩니다.

## REST API

| 메서드 | 경로 | 기능 |
| --- | --- | --- |
| GET | `/api/teams` | 구단 목록 |
| GET | `/api/catalog` | 개막 카탈로그 적재 상태 |
| GET | `/api/players?team=ATL&position=PG` | 원본 선수 목록 및 필터 |
| GET | `/api/players/{id}` | 원본 선수 상세 |
| POST | `/api/saves` | `teamCode`로 지정한 구단의 저장 생성 |
| GET | `/api/saves` | 요청자 저장 목록 |
| GET | `/api/saves/{id}` | 배정 구단 선수단과 연봉 총액 |
| GET | `/api/saves/{id}/roster?team=ATL` | 해당 저장의 구단별 현재 로스터와 연봉 총액 |
| GET | `/api/saves/{id}/matchup?opponent=ATL` | 양 팀 선수단·라인업·전술 |
| PUT | `/api/saves/{id}/lineup` | 선발 5명과 출전 시간 저장 |
| POST | `/api/saves/{id}/lineup/auto` | 자동 라인업 또는 출전 시간 재배정 |
| GET | `/api/saves/{id}/lineup/needs` | 부족 인원과 포지션 조회 |
| PUT | `/api/saves/{id}/tactic` | 사용자 구단 전술 저장 |
| POST | `/api/saves/{id}/matches` | 경기 전체 계산 및 기록 저장 |
| GET | `/api/saves/{id}/matches` | 완료 경기 목록 |
| GET | `/api/saves/{id}/matches/history` | 시즌·구단·경기 종류별 완료 기록 및 페이지 조회 |
| GET | `/api/saves/{id}/matches/{matchId}` | 쿼터·선수별 기록 조회 |
| GET | `/api/saves/{id}/season` | 시즌 대시보드·다음 경기·순위·대진표 |
| GET | `/api/saves/{id}/season/schedule` | 정규시즌 또는 플레이오프 일정 |
| POST | `/api/saves/{id}/season/advance` | 날짜/다음 경기/정규시즌 종료까지 진행 |
| POST | `/api/saves/{id}/season/games/{gameId}/simulate` | 일정의 한 경기 즉시 계산 |
| GET | `/api/saves/{id}/season/standings` | 동·서부 순위 |
| GET | `/api/saves/{id}/season/player-stats` | 정규시즌/플레이오프 선수 기록과 검색 |
| GET | `/api/saves/{id}/season/playoffs` | 플레이오프 시리즈 목록 |
| GET | `/api/saves/{id}/season/final-results` | 네 시즌 완료 후 최종 결과 |
| POST | `/api/saves/{id}/season/playoffs/series/{seriesId}/skip` | 시리즈 스킵 |
| POST | `/api/saves/{id}/season/playoffs/skip` | NBA 파이널까지 스킵 |

구단 운영실 API는 `/api/saves/{id}/market` 아래에서 제공됩니다. [거래 및 계약 API](docs/front-office.md#api)

저장 API의 `X-Save-Key` 헤더는 32바이트 난수의 소문자 16진수 표현입니다. 서버는 키의 해시를 보관합니다.

[데이터 출처, JSON 규격, 단계별 DB 설계](docs/design.md)
