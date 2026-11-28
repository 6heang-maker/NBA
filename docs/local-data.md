# 실제 선수 데이터 로컬 가져오기

## 자료와 이용 조건

ZenGM의 현재 라이선스는 ZenGM 소스 열람과 개인 PC에서의 비공개 실행을 허용한다. 그 문서는 소스코드 조건을 다루며, 역사 리그 내보내기에서 얻은 선수 데이터나 게임 능력치를 별개 게임에 가져와 사용할 수 있는 조건까지 명시하지 않는다. ZenGM은 **Tools → Export League** 자체를 공식으로 제공한다. 현 클라우드 네트워크에서 게임 사이트에 접근할 수 없으므로 사용하려는 내보내기는 PC에서 이용 조건을 확인하고 직접 받는다. [ZenGM 라이선스](https://github.com/zengm-games/zengm/blob/master/LICENSE.md) · [내보내기 기능](https://github.com/zengm-games/zengm.com/blob/master/src/posts/2014-06-17-new-customization-features-full-league-importexport-and-draft-class-import.html)

FiveThirtyEight는 데이터에 CC BY 4.0을 부여한다. `modern_RAPTOR_by_team.csv`를 사용하면 개막 이전 NBA 출전 기록에서 추정 능력치를 계산할 수 있다. RAPTOR에는 2018-10-16 일반·투웨이 명단, 생년월일, 계약, 미지명자나 지명권 거래가 없다. `nbadb`의 MIT 표기는 저장소 소스 라이선스로 확인했다. 이 확인만으로 그 프로젝트가 NBA에서 받은 자료나 계약 파일의 재사용 조건을 확정할 수 없으므로 기본 입력으로 선택하지 않았다. [FiveThirtyEight 이용 조건](https://github.com/fivethirtyeight/data#readme) · [RAPTOR 출처](https://github.com/fivethirtyeight/data/tree/master/nba-raptor) · [nbadb 출처](https://github.com/wyattowalsh/nbadb)

역사 리그 내보내기에서 예비 확인한 2019·2020·2021 후보 수는 138·101·141명이다. 30개 팀에 배정된 534명은 팀당 15~22명이며 2018-10-16 확정 로스터 인원으로 사용할 수 없다. 미지명 후보의 실제 참가 여부, 개막 FA·투웨이·계약, 이후 첫 NBA 진입, 개막 전 지명권 소유 관계는 별도 증거가 필요하다. 프로젝트의 플레이용 DB에 실제 개막 카탈로그는 아직 등록되지 않았다. [이전 원본 조사](data-sources.md)

## 독립 자료로 개막 명단 보완

리그를 만들 때 표시된다면 **Real Player Determinism**을 `0%`로 두고, 능력치가 생성된 직후 내보낸다. 이 설정은 이후 성장에 실제 경력을 따라가게 하는 게임 기능을 끄는 설정이다. 내보낸 능력치 자체가 어떤 평가 자료에서 계산되었는지까지 보증하지는 않는다. 이전 시즌 수치만 계산에 쓰려면 RAPTOR 방식을 사용한다.

`--opening-rosters`에는 같은 시점의 기계 판독용 명단을 넣는다. JSON은 아래 형식에 30개 구단을 모두 넣고 일반 선수 10~15명을 둔다. CSV도 사용할 수 있다. CSV 열은 `openingDate,source,teamCode,playerId,status`이며 상태는 `STANDARD`, `TWO_WAY`, `FA` 중 하나다. FA 행의 팀 코드는 비워 둔다. 키는 BBGM의 `srID`다.

```json
{
  "openingDate": "2018-10-16",
  "source": "자료 이름과 명단을 확인한 근거",
  "teams": {"ATL": {"roster": ["예시-id"], "twoWay": ["투웨이-예시-id"]}},
  "freeAgents": ["FA-예시-id"]
}
```

명단에 지정한 팀과 BBGM 팀이 다르거나 BBGM 팀 배정이 해제된 행은 `openingDifferences`에 원본 팀·확인한 분류와 함께 기록된다. 분류 근거가 없는 항목은 `UNCONFIRMED`로 보고한다. 팀당 15명을 맞추기 위한 자동 잘라내기나 임의 팀 배정은 하지 않는다. 투웨이의 개막 소속은 `historical.openingTwoWayTeam`에 남기며 지금 게임에서는 일반 FA 후보가 된다. 별도 명단 없이 검사할 때는 `UNVERIFIED_EXPORT_ASSIGNMENTS`로 표시되고 팀별 인원 제한을 초과하면 변환이 실패한다.

`--supplement`로 독립 출처가 확인한 사실을 보완할 수 있다. 확인하지 못한 키는 비워 둔다. 원본 파일에 없는 확인된 신규 진입자는 해당 시즌의 **Preseason** 내보내기를 `--debut-export 2020=파일`처럼 함께 지정한다. `2020`은 2019–20 시즌을 뜻한다. 이미 드래프트에 등록된 선수는 FA로 다시 추가하지 않는다. 후보의 지명 구단과 계약은 게임 안에서 결정한다.

```json
{
  "source": "신원·계약·데뷔 또는 드래프트 정보를 확인한 자료",
  "players": {
    "예시-id": {"birthDate": "1990-04-28", "nbaDebutSeasonEndYear": 2012,
      "historicalDraftYear": 2011, "historicalDraftRound": 1, "historicalDraftPick": 12,
      "openingContract": {"salary": 1234000, "endYear": 2020}}
  }
}
```

`--draft-picks`에는 `{"asOf":"2018-10-16","pickTransfers":[{"year":2019,"round":1,"originalTeam":"ATL","ownerTeam":"BOS"}]}`와 같은 구조로 증거가 있는 거래만 입력한다. 위 팀 값은 형식 예시다. 기준일 뒤에 발생한 거래와 보호·스왑으로 확정되지 않은 소유 관계는 입력에서 제외한다. 기본 지명권 180개는 게임이 생성한다. 실제 이전 내역이 확인되지 않은 경우 기본 원소유 구단이 사용된다.

## 게임용 능력치와 연봉

BBGM 변환은 해당 선수의 개막·드래프트·진입 연도를 넘지 않는 능력치 행을 사용한다. `ovr`, `pot`, `ins`, `fg`, `tp`, `ft`, `pss`, `drb`, `reb`, `spd`, `oiq`, `diq`를 게임 항목에 연결하며 수비와 수비 IQ에 `diq`를 쓴다. 제공되는 `stre`는 출처의 게임 수치로 보존한다. 정확한 생일이 있으면 기준 날짜의 만 나이를 적용하고, 생년만 있으면 연도 차이를 `BIRTH_YEAR_ESTIMATE`로 표시한다.

RAPTOR는 2017–18 정규시즌부터 읽고 출전 표본이 부족할 때 2013–14까지 거슬러 올라간다. 최대 900분의 박스 공격·수비 지표를 출전 시간으로 가중하고, 중립 300분을 더해 작은 표본의 영향을 낮춘다. 포지션·나이·신체 정보와 결합해 세부 능력치를 0~100으로 계산한다. 선수별 3점 성공률, 힘, 스피드의 실측값을 의미하지 않는다. 개막 이후 NBA 기록은 계산에서 제외된다. 이전 NBA 기록이 없는 선수는 `POSITION_AGE_SIZE_ESTIMATE`로 표시된다. 드래프트 전 독립 평가가 주어진 선수 자료에 없는 경우 이를 실제 평가로 간주하지 않는다. [계산 코드](../scripts/real_ratings.py)

연봉은 달러로 변환한다. 확인된 개막 계약을 우선하고 BBGM에선 2019년 계약 이력 또는 Preseason 계약 금액을 사용한다. `sourceSalary`는 입력의 개막 연봉이고 `gameSalary`는 하드캡을 적용한 개막 연봉이다. 원본 구단 합계가 101,869,000달러를 넘으면 모든 계약에 같은 비율을 적용한다. 선수별 조정액은 `max(1, floor(개별 원본 연봉 × (캡 − 15) / 구단 원본 합계))`다. 게임에서는 조정한 연간 금액을 계약이 끝날 때까지 사용하고, 실제 연도별 지급 일정을 재현하지 않는다. **구단 재정**은 현재 게임 연봉과 원본 개막 연봉을 구분한다.

## Basketball GM 수치를 쓰지 않는 경로

아래 명령은 재사용할 수 있는 RAPTOR 파일을 로컬에 받는다. BBGM 프로필 사용 조건을 확인했지만 초기 능력치는 독립 계산을 원한다면 기존 변환 명령에 `--ratings-raptor .\data\private\raptor.csv`를 더한다.

```powershell
New-Item -ItemType Directory -Force .\data\private | Out-Null
Invoke-WebRequest -Uri 'https://raw.githubusercontent.com/fivethirtyeight/data/master/nba-raptor/modern_RAPTOR_by_team.csv' -OutFile .\data\private\raptor.csv
```

별개의 이용 가능한 출처에서 선수 기본 정보·개막 계약·드래프트·진입 분류를 확보했다면 아래 CSV를 이용한다. 필요한 열은 `id,name,birthYear,position,heightInches,weightPounds,entryType,entryYear,teamCode,salary,contractEndYear`다. RAPTOR 결합에 다른 식별자가 필요하면 `raptorId`를 추가한다. `birthDate`, `openingTwoWayTeam`, `nbaDebutSeasonEndYear`, `historicalDraftYear`, `historicalDraftRound`, `historicalDraftPick`도 선택할 수 있다. `entryType`은 `ROSTER`, `FA`, `DRAFT`, `DEBUT`이다. `ROSTER` 외의 행은 팀 공란과 0달러·계약 종료 0을 가진다. 개막 연도 표기는 2019다.

```powershell
py -3 .\scripts\convert-nba-facts.py .\data\private\verified-facts.csv `
  --source '<확인한 2018-10-16 명단, 계약 및 진입 자료>' `
  --reuse-basis '<사실 자료의 이용 근거>' --ratings-raptor .\data\private\raptor.csv `
  --output .\data\private\real-catalog.json --report .\data\private\import-report.json
if ($LASTEXITCODE -ne 0) { throw '변환 보고서를 확인하세요.' }
.\run.ps1 -Mode Real
```

변환 성공 시 보고서에 출처별·연도별 카운트, 구단별 인원과 두 연봉 합계, 중복 식별자와 범위를 남긴다. 앱을 시작하려면 30팀 모두 10~15명과 드래프트 연도별 후보 60명 이상이 필요하다. 카탈로그 변경을 적용할 때는 별도 DB를 사용한다. 기존 DB에 다른 카탈로그를 지정하면 SHA-256 검사가 저장 덮어쓰기를 막는다.

## 저장과 백업

같은 브라우저에서 `http://localhost:8080`을 열면 저장 목록에서 이어 할 수 있습니다. 다른 PC나 브라우저에서도 이어 하려면 아래 파일과 키를 개인적으로 보관합니다. 기본 실제 모드의 경로이며, `-Profile Final`을 사용했다면 `real` 대신 `real-final`이 붙은 파일을 보관합니다.

- `Ctrl+C`로 서버를 닫고 `.\run.ps1 -Mode Real -Action Backup`으로 생성한 `.local/backups/`의 SQL 파일
- `data/private/real-catalog.json`과 `.local/real.env`
- 브라우저에서 `F12`를 누른 뒤 **Application(애플리케이션) → Local Storage(로컬 저장소) → http://localhost:8080**에 표시되는 `nba-gm-save-key` 값

### Windows에서 별도 프로필로 복원

기본 실제 모드 백업을 새 `Restored` 프로필로 복원하는 예시입니다. 실행 중인 서버는 `Ctrl+C`로 닫고 원래 프로필의 DB도 `.\run.ps1 -Mode Real -Action Stop`으로 종료합니다. 복사해 둔 카탈로그와 `.env`를 아래 원본 위치에 둡니다. SQL 파일 경로는 실제 백업 이름으로 바꿉니다. `Final` 백업에서 복원한다면 `$backupCatalog`와 `$backupConfig`의 경로를 `real-final-catalog.json`과 `real-final.env`로 바꾸고, DB 종료 명령에도 `-Profile Final`을 붙입니다.

```powershell
$backupSql = (Get-Item -LiteralPath '.\.local\backups\nba-real-YYYYMMDD-HHMMSS-fff.sql' -ErrorAction Stop).FullName
$backupCatalog = (Get-Item -LiteralPath '.\data\private\real-catalog.json' -ErrorAction Stop).FullName
$backupConfig = (Get-Item -LiteralPath '.\.local\real.env' -ErrorAction Stop).FullName
$restoreProject = 'nba-local-real-restored'
$restoreConfig = '.\.local\real-restored.env'
$restoreCatalog = '.\data\private\real-restored-catalog.json'
$existingVolume = docker volume ls --filter "name=^$($restoreProject)_nba-db$" --format '{{.Name}}'
if ($LASTEXITCODE -ne 0 -or $existingVolume -or (Test-Path $restoreConfig) -or (Test-Path $restoreCatalog)) {
    throw '복원에는 아직 사용하지 않은 새 프로필이 필요합니다.'
}
$passwordLine = Get-Content -LiteralPath $backupConfig | Where-Object { $_ -match '^NBA_DB_PASSWORD=[a-f0-9]{64}$' }
if (@($passwordLine).Count -ne 1) { throw '백업에 사용된 .env 파일을 확인하세요.' }

Copy-Item -LiteralPath $backupCatalog -Destination $restoreCatalog -ErrorAction Stop
Copy-Item -LiteralPath $backupConfig -Destination $restoreConfig -ErrorAction Stop
$previousPort = [Environment]::GetEnvironmentVariable('NBA_DB_PORT', 'Process')
$previousPassword = [Environment]::GetEnvironmentVariable('NBA_DB_PASSWORD', 'Process')
try {
    $env:NBA_DB_PORT = '13327'
    $env:NBA_DB_PASSWORD = $passwordLine.Substring('NBA_DB_PASSWORD='.Length)
    $restoreCompose = @('compose', '-p', $restoreProject)
    docker @restoreCompose up -d --wait db
    if ($LASTEXITCODE -ne 0) { throw '복원용 MariaDB를 시작하지 못했습니다.' }
    docker @restoreCompose cp $backupSql 'db:/tmp/nba-restore.sql'
    if ($LASTEXITCODE -ne 0) { throw '백업 파일을 복사하지 못했습니다.' }
    docker @restoreCompose exec -T db sh -c 'MYSQL_PWD=$MARIADB_PASSWORD mariadb --user=$MARIADB_USER $MARIADB_DATABASE < /tmp/nba-restore.sql'
    if ($LASTEXITCODE -ne 0) { throw '백업을 읽지 못했습니다. 원본 프로필은 보존되어 있습니다.' }
    docker @restoreCompose exec -T db rm -f /tmp/nba-restore.sql
} finally {
    [Environment]::SetEnvironmentVariable('NBA_DB_PORT', $previousPort, 'Process')
    [Environment]::SetEnvironmentVariable('NBA_DB_PASSWORD', $previousPassword, 'Process')
}
.\run.ps1 -Mode Real -Profile Restored
```

복원한 PC에서 `http://localhost:8080`을 열고 같은 위치의 `nba-gm-save-key` 값을 보관한 값으로 바꾼 뒤 새로고침합니다. 같은 브라우저를 사용하면 기존 키로 저장 목록을 확인합니다. 카탈로그, 환경 파일, DB 덤프와 저장 키는 개인적으로 보관합니다.
