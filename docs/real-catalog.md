# 실제 선수 카탈로그

Windows에서 Python 3.10+, Java 24 JDK, Docker Desktop을 준비하고 프로젝트 폴더에서 실행합니다. 새 프로필의 카탈로그가 없으면 다운로드, 변환, 검증, MariaDB 시작과 앱 실행이 한 명령으로 이어집니다.

```powershell
.\run.ps1 -Mode Real
```

브라우저에서 `http://localhost:8080`을 엽니다. 다운로드 캐시와 실제 카탈로그는 `data/private/`에 저장합니다. 실제 모드는 별도의 MariaDB 볼륨을 사용합니다. 기존 실제 게임이 있으면 같은 모드·프로필과 기존 카탈로그로 이어 할 수 있습니다. 새 카탈로그를 사용할 때는 기존 서버와 DB를 종료하고 `-Profile Final`을 추가합니다. [실행과 백업](../README.md#windows-powershell에서-실행)

## 출처와 이용 조건

| 자료 | 적용 범위 | 이용 조건 |
| --- | --- | --- |
| SportsDataverse의 ESPN 기반 `hoopR-nba-data` | 경기 일정·명단, 선수 프로필, 경기 기록, 일부 드래프트 신체 정보, ESPN과 NBA 선수 ID 연결 | 데이터·문서·코드에 CC BY 4.0. [라이선스](https://github.com/sportsdataverse/hoopR-nba-data/blob/781d8bb2be73cbecb10f0742ba5ddcb0182a7ac2/LICENSE.md) |
| SportsDataverse의 NBA Stats 기반 `hoopR-nba-stats-data` | 각 팀 첫 경기 비활성 명단, 드래프트 라운드·전체 순번, 컴바인 신체측정 참가 명단, 시즌 선수 프로필 대조 | 데이터·문서·코드에 CC BY 4.0. [라이선스](https://github.com/sportsdataverse/hoopR-nba-stats-data/blob/afa642d212363c8a11eb746a8b20e94aef43f0f7/LICENSE.md) |
| FiveThirtyEight의 `modern_RAPTOR_by_team.csv`, `historical_RAPTOR_by_player.csv` | 개막 이전 경기 능력치 추정과 첫 NBA 출전 시즌 대조 | CC BY 4.0. [데이터와 설명](https://github.com/fivethirtyeight/data/tree/4c1ff5e3aef1816ae04af63218015066e186c147/nba-raptor) · [라이선스](https://github.com/fivethirtyeight/data/blob/4c1ff5e3aef1816ae04af63218015066e186c147/LICENSE) |

이 프로젝트는 위 자료의 필드를 정규화하고 확인할 수 없는 계약과 게임 능력치를 계산합니다. ESPN과 NBA Stats 자료는 SportsDataverse의 공개 릴리스에서 받습니다. 컴바인 신체측정 Parquet 읽기에 DuckDB를 사용하며, `run.ps1`은 데이터 변환용 가상환경에 `scripts/requirements-data.txt`의 버전을 설치합니다. [SportsDataverse 릴리스](https://github.com/sportsdataverse/sportsdataverse-data/releases) · [CC BY 4.0 조건](https://creativecommons.org/licenses/by/4.0/)

## 실제 기록과 추정값의 범위

- **개막 로스터**는 2018년 10월 16~18일 각 구단의 첫 정규시즌 ESPN 명단과 NBA Stats의 비활성 명단을 합칩니다. ESPN 명단 388명 중 첫 경기 미출전으로 기록된 62명을 유지하고 NBA Stats 비활성 명단에서 다른 62명을 추가했습니다. 같은 선수로 연결된 비활성 선수가 여유 자리보다 많으면 개막 이전 시즌 출전 시간과 신인 지명 순번으로 우선순위를 정합니다. 40명은 15인 제한으로, 3명은 신원 연결 근거 부족으로 남았습니다. 부상 사유, 일반·투웨이 계약 유형, 10월 16일 이후 첫 경기 전까지의 이동은 이 자료로 확정할 수 없습니다. `openingInactiveNeedsReview`에 해당 선수를, `openingGameDates`에 구단별 증거 날짜를 남깁니다.
- **개막 FA**는 개막 로스터와 별도로 확인한 실제 자유계약자 명단이 필요합니다. 현재 91명은 2018–19 시즌에 등장했으나 개막 명단에 반영되지 않은 실제 인물로 구성한 게임용 FA입니다. `GAME_FA`로 표시합니다.
- **선수 프로필**은 이름·생년월일·포지션·신장·체중을 선수 프로필이나 드래프트 자료에서 읽습니다. 생일과 개막·드래프트·진입 시점으로 만 나이를 계산합니다. `nba_stats_rosters/rosters_2019.csv`에서 신원을 대조할 수 있었던 개막 선수 390명 중 정규화한 이름은 389명, 생년월일은 387명, 포지션 계열은 379명 일치했습니다. 신장은 355명이 1인치 이내, 체중은 346명이 10파운드 이내였습니다. 시즌 자료의 측정 시점과 포지션 표기가 다르므로 원본 값을 유지했습니다. 다른 생년월일 3건도 개막 만 나이는 같았습니다. 개막 450명에 추정 프로필 항목은 없고, 카탈로그 전체에는 신장 5건, 체중 6건, 포지션 6건, 생년월일 29건의 추정 항목이 있습니다.
- **선수 능력치**는 2017–18 정규시즌을 우선하며 출전 시간이 부족하면 2016–17을 더합니다. 최대 900분의 야투·자유투·3점·득점·어시스트·리바운드·스틸·블록을 사용합니다. 표본이 작은 슈팅 수치는 리그 기준에 가깝게 완화합니다. 추가 자료는 2017–18까지의 RAPTOR입니다. NBA 과거 기록이 없으면 나이·포지션·체격과 제한된 드래프트 스카우팅 가중치를 사용합니다. 2018–19 이후 기록은 선수의 존재·진입 시즌 분류에만 사용합니다.
- **드래프트**는 실제 지명자 60명씩과 NBA 컴바인 신체측정 참가자를 후보로 넣습니다. 컴바인 참가자는 기존 NBA 선수나 확인된 이후 지명자를 제외합니다. 같은 해 실제 NBA 진입도 확인된 경우와 최종 드래프트 참가 자격을 확인할 수 없는 경우를 화면에 표시합니다. 게임에서 팀이 선수와 순번을 정하며, 60명에 들지 않은 후보는 게임 FA로 이동합니다. `draft_2020.csv`처럼 NBA Stats 파일명은 지명 후 시작하는 시즌의 종료 연도입니다.
- **별도 신규 진입**은 NBA 실제 첫 출전 시즌을 사용합니다. 드래프트 풀에 이미 들어간 선수와 이전 NBA 출전이 확인된 선수는 제외합니다. `entryYear`는 `ROSTER`, `FA`, `DEBUT`의 경우 시즌 종료 연도입니다(`2020`은 2019–20). `DRAFT`의 경우 실제 드래프트 연도이며, 게임에서는 해당 종료 연도의 시즌이 끝난 뒤 진행됩니다.
- **샐러리캡**은 게임 적용 연봉이 팀당 101,869,000달러를 넘으면 같은 비율로 보정합니다. 개막 계약은 확인된 연봉과 만료 연도를 각각 우선합니다. 추정이 필요한 경우 종합 능력치·나이, 신인이라면 지명 순위·라운드를 사용합니다. 구단 재정은 확인된 개막 원본 연봉, 현재 게임 연봉, 계약 만료 연도, 남은 계약 기간과 금액·만료의 확인 여부를 각각 표시합니다.

| 카탈로그 분류 | 기존 879명 | 보강 907명 |
| --- | ---: | ---: |
| 개막 로스터 | 388 | 450 |
| 게임용 FA | 143 | 91 |
| 2019 드래프트 | 60 | 81 (실제 지명 60, 컴바인과 NBA 진입 16, 컴바인만 5) |
| 2020 드래프트 | 60 | 78 (실제 지명 60, 컴바인과 NBA 진입 13, 컴바인만 5) |
| 2021 드래프트 | 60 | 83 (실제 지명 60, 컴바인과 NBA 진입 12, 컴바인만 11) |
| 2019–20 별도 신규 진입 | 63 | 46 |
| 2020–21 별도 신규 진입 | 35 | 21 |
| 2021–22 별도 신규 진입 | 70 | 57 |

카탈로그 검증에서 중복 ID와 중복 이름은 0건이었습니다. `real-import-report.json`의 `entryTypes`, `draftEvidence`, `profileEstimates`, `salaryBasis`, `contractEndBasis`, `salaryAdjustments`에서 세부 수치와 추정 근거를 확인할 수 있습니다.

## 확인된 계약 및 지명권 보완

새 프로필을 실행하기 전에 `data/private/opening-contracts.csv`와 `data/private/opening-picks.json`을 두면 자동 적용됩니다. 변환만 따로 실행할 수도 있습니다. 계약 표에서 금액이나 만료 연도 중 하나만 확인됐다면 반대쪽을 공란으로 둡니다. `playerId`는 변환 카탈로그의 `espn-...` 식별자이고, `endYear`는 계약 마지막 시즌의 종료 연도입니다. 아래 값은 형식 예시입니다.

```csv
playerId,asOf,source,salary,endYear
espn-123,2018-10-16,개막 날짜와 근거 문서,5000000,2020
```

지명권은 `asOf`, `source`, `pickTransfers`가 있는 JSON을 사용합니다. 각 항목은 `year`, `round`, `originalTeam`, `ownerTeam`입니다. 거래일이 확인된 경우 `tradedOn`을 추가하며 입력 날짜는 2018년 10월 16일 전이어야 합니다. 확정되지 않은 보호·스왑 조건은 제외합니다. 입력된 확정 거래는 원소유 구단을 유지하면서 현재 소유 구단만 바꿉니다.

```powershell
py -3 -m pip install -r .\scripts\requirements-data.txt
py -3 .\scripts\build-real-catalog.py `
  --contracts .\data\private\opening-contracts.csv `
  --draft-picks .\data\private\opening-picks.json `
  --output .\data\private\real-final-catalog.json `
  --report .\data\private\real-final-import-report.json
```

이 명령은 사용 이력이 없는 `Final` 프로필을 준비하는 예시입니다. 생성한 카탈로그로 `run.ps1 -Mode Real -Profile Final`을 실행합니다.

확인한 공개 출처에서 2018년 10월 16일 기준으로 검증할 수 있는 계약은 확보하지 못했습니다. Bender 변환 표는 2016년까지 제공됩니다. 추가로 검토한 2018–19 연봉 표에서는 만료 연도·개막 기준일·데이터 재사용 조건을 함께 확인할 수 없었습니다. Spotrac과 HoopsHype는 검증 환경에서 접근할 수 없었습니다. NBA, RealGM, Pro Sports Transactions의 거래 원문과 공개 GitHub 거래 자료에서도 개막 기준의 소유권과 재사용 근거를 확인할 수 없었습니다. 기본 변환은 개막 계약 450건에 추정치를 사용하고, 총 180개 지명권은 원소유 구단에 배정합니다. [Bender 자료](https://github.com/atlhawksfanatic/bender-salaries) · [2018–19 연봉 후보 자료](https://github.com/jeremydumalig/SalaryCapGame) · [거래 후보 자료](https://github.com/brucegav/nba-trades-database)
