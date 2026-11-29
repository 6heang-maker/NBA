# 5단계 드래프트와 오프시즌

## 순서와 날짜

파이널 종료 후 사용자가 오프시즌을 시작한다. 이전 시즌을 재원으로 한 남은 FA 제안을 먼저 마감하고, 종료 날짜와 우승 팀을 저장한다. 기존 시즌 기록을 읽어 선수를 성장·노화시키고, 은퇴와 계약 만료 및 연장 적용을 처리한다. 이때부터 다음 시즌 캡이 적용되고 트레이드가 열린다.

로터리 버튼은 게임 시간을 드래프트 날까지 진행하고 지명 순서를 확정한다. 드래프트가 완료되면 미지명 선수 및 다음 시즌의 `DEBUT` 선수를 등록하고 3일 FA 경쟁을 재개한다. 희망에 따라 신인 계약과 명단 정리를 진행한다. 개막 날짜까지 경과하는 날짜의 시장 이벤트가 실행되며, 30개 구단의 선수·연봉·라인업을 다시 검사한 후 새 일정 645경기를 만든다.

| 드래프트 | 날짜 | 다음 시즌과 예정 개막 |
| --- | --- | --- |
| 2019 | 2019-06-20 | 2019–20 · 2019-10-22 |
| 2020 | 2020-11-18 | 2020–21 · 2020-12-22 |
| 2021 | 2021-07-29 | 2021–22 · 2021-10-19 |

기존 `SEASON_END_YEAR`를 사용한다. 예를 들어 `DEBUT.entryYear=2020`은 2019–20 시즌의 FA 풀에 등록한다. 가상 원본 카탈로그의 포맷과 선수 776명은 그대로 사용한다. 후속 시즌도 43라운드를 해당 달력에 배치한다. 2019–20의 2020-03-12~2020-07-29는 휴지기로 제외한다. 명단 해결로 예정 개막이 늦어지면 준비를 마친 다음 날을 개막으로 사용하며 시즌 마감일과 트레이드 마감일은 시즌 달력의 값이다.

## 로터리, 지명, 신인 계약

- 정규시즌 전체 승률·득실차·득점·저장된 동률 순서의 역순으로 원소유 구단을 정렬한다. 각 컨퍼런스 9~15위의 14개 구단에는 성적이 낮은 순서로 14장부터 1장까지 배정하고, 당첨 구단을 제거하며 4개 순번을 추첨한다. 나머지 10개 로터리 구단과 플레이오프 진출 16개 구단을 각 그룹의 역순으로 잇는다. 2라운드는 전체 역순이다.
- 순번은 `GamePick.pickNumber`에 저장한다. 드래프트에서 해당 순번을 쓰는 구단은 지명 당시에 지명권을 갖고 있는 구단이다. 새로고침은 이미 확정한 순번을 읽는다.
- 기본 예상 가치는 `종합 + 0.80 × 성장 여지 + 0.8 × max(0, 24 − 나이)`다. 성장 여지는 `max(0, 잠재력 − 종합)`이다. 자동 지명은 여기에 기존 포지션 수요 × 10과 운영 방향, 순번별 `[-2, 2]` 난수를 더한다. 우승 경쟁은 `0.50 × (종합 − 55) − 0.25 × 성장 여지`, 리빌딩은 `0.65 × 성장 여지 + 1.1 × max(0, 23 − 나이)`를 추가한다. 먼저 지명한 같은 구단의 계약권도 포지션 계산에 반영한다.
- 1라운드 `n`번의 연봉은 `6,000,000 − 160,000 × (n − 1)`달러에 3년, 2라운드 `n`번은 `1,000,000 − 10,000 × (n − 31)`달러에 2년이다. 이 금액은 프로젝트 게임용이다.
- 지명 결과와 계약권을 저장한 뒤 계약할 때만 현 연봉·예약·인원을 검사한다. 무계약 지명 선수는 계약권만 보유하며 FA 목록과 경기에는 들어가지 않는다. 계약권을 포기할 경우 해당 선수는 FA가 된다.

## 성장, 은퇴, 연장

정규시즌 출전 시간과 기록에서 36분당 경기 지표를 계산한다. 지표는 `득점 + 0.7×리바운드 + 0.9×어시스트 − 0.65×턴오버`다. 실제 36분당 수치와 기대치 `20 + 0.4×(종합−60)`의 차이를 12로 나누고 −1~1로 제한한다. 시즌 출전이 60분 미만이면 이 항목의 효과는 0이다.

나이군 기본 변화는 22세 이하 +1.9, 23~25세 +1.0, 26~29세 +0.1, 30~32세 −0.9, 33세 이상 −2.1이다. 여기에 성장 여지 × 연령 계수(25세 이하 .11, 26~29세 .05, 30세 이상 0), `0.7 × min(1, 출전 초 / 60,000) × 경기 지표 보정`, 난수 `[-1, 1]`을 더한다. 세부 항목별 난수와 연령 보정을 적용한 뒤 변화를 ±5로 제한한다. 잠재력은 기본 변화의 0.6배를 반올림하고 27세 이상이면 1을 빼며, 변화폭은 ±5다. 종합은 골밑슛·3점슛·패스·수비에 가중치 2, 나머지에 1을 주고 기존 값의 ±6 안으로 제한한다. 모든 수치는 0~100으로 유지하고 나이는 1년을 더한다.

30세 미만 은퇴 확률은 0이다. 30~32세의 기본값은 `0.006×(나이−29)`, 33세 이상은 `0.035+0.055×(나이−33)`다. 여기에 `(65−종합)×0.002`를 더하고, 33세 이상이면서 출전이 300분 미만이면 0.06을 더한다. 다음 시즌 계약이 있으면 0.025를 빼고, 없으면 0.035를 더한다. 마지막으로 `0.035×경기 지표 보정`을 뺀다. 최종 확률은 30~32세 0~3.5%, 33세 이상 0~75%다. 은퇴는 계약과 소속을 해제하며 경기 기록은 당시 소속으로 남긴다.

계약이 남은 선수는 소속을 유지하고, 계약이 끝나면 FA가 된다. 조기 연장 계약은 현재 연봉과 만료를 보존한 상태로 다음 시즌부터 적용된다. 트레이드나 FA를 검증할 때에도 해당 시즌별 예정 연봉을 합산한다. 제공된 네 시즌 뒤까지 계약이 이어질 경우 계획용 한도로 마지막 캡을 사용한다. 4단계에서 즉시 적용한 연장은 실제 당시 계약으로 보존한다.

## 개막 요건과 자동 운영

오프시즌에는 10명 미만도 허용한다. 새 시즌 직전에는 10~15명, FA 예약을 포함한 캡, 선발 5명과 팀 240분을 모두 확인한다. 평소 컴퓨터 구단은 월요일에 자동 거래를 검토하고 기존 3일 FA 경쟁에 참여한다. 개막 준비에서는 계약권과 시즌별 캡을 확인하고, 최소 인원에 못 미치는 구단에 중복되지 않는 FA 제안을 우선 배정한다. 가능하면 컴퓨터 구단당 13명을 확보한다. 첫 시장 마감 후에도 10명 미만이면 필요한 구단에 한해 한 번 더 제안한다. 이때 계약 여유가 필요하면 연봉 대비 전력을 기준으로 계약을 정리한다.

FA로 최소 인원을 채울 수 없는 경우 게임 내 가상 대체 선수를 최저 연봉 1년 계약으로 생성한다. 선수 이름과 계약 기록에 표시하며 원본 카탈로그와 다른 저장에는 포함하지 않는다. **다음 시즌 시작**은 컴퓨터 구단을 먼저 보충한다. 사용자 구단의 자동 영입·방출은 **부족한 선수 자동 영입** 또는 **개막 준비 자동 완료**를 선택했을 때 적용한다. 필요한 선수 수와 남은 캡을 화면에서 확인할 수 있다.

## DB 호환과 검증

`offseason`, `rookie_right`, `player_development` 테이블을 추가한다. 기존 `scheduled_game`·`game_match`의 시즌 컬럼으로 기록을 구분하며, 새 `playoff_series.season_end_year`가 없는 행은 2018–19 포스트시즌으로 읽는다. `save_game.offseason_active`로 기존 MariaDB 단계 enum 값을 보존한다. `game_player`의 계약권 및 연장 컬럼, `free_agent_offer.start_season_end_year`, `trade_record.offseason`도 추가한다. 4단계 FA 제안의 연도가 비어 있으면 2019로 처리한다. 같은 저장 행을 잠그고 지명·계약·개막을 처리한다.

기존 DB에서 실행하기 전에 앱을 잠깐 중지하고 덤프를 보관한다. 기존 DB에 적재된 카탈로그를 그대로 사용한다. [MariaDB 덤프 명령](front-office.md#db-변경-및-백업)

```bash
./gradlew clean build
python3 scripts/smoke-test.py
python3 scripts/test-market.py --free-agency --season
python3 scripts/test-offseason.py
```

실제 재시작도 포함해 검증할 때 새 검증 DB에서 `scripts/test-offseason.py --draft-checkpoint <임시파일>`까지 실행한다. 앱을 다시 시작한 뒤 `scripts/test-offseason.py --resume <임시파일>`을 실행한다.

검증용 MariaDB에서 4단계로 만든 저장과 새로 만든 5단계 저장을 각각 2019–20 첫 경기까지 진행했다. 지명 중 서버를 재시작한 뒤 같은 순번·선택이 유지되었다. 2018–19 순위·대진·선수 통계는 전환 전후 동일했다. 최종 버전은 가상 카탈로그로 세 오프시즌과 네 파이널을 끝냈고, 2,580경기와 이전 시즌 기록을 서버 재시작 후에도 읽었다. [최종 실행과 검증](../README.md#네-시즌-완료와-최종-결과)

## 변경 파일과 조회 경로

아래 Java 클래스는 `src/main/java/com/nbagm/` 아래에 있다.

| 위치 | 추가 | 수정 |
| --- | --- | --- |
| `controller/` | `OffseasonController` | `SeasonController` |
| `entity/` | `Offseason`, `PlayerDevelopment`, `RookieRight` | `FreeAgentOffer`, `GameMatch`, `GamePick`, `GamePlayer`, `PlayoffSeries`, `SaveGame`, `SeasonPhase`, `TradeRecord` |
| `market/` | | `ClubBudget` |
| `repository/` | `OffseasonRepository`, `PlayerDevelopmentRepository`, `RookieRightRepository` | `GameMatchRepository`, `PlayerRepository`, `PlayerStatRepository`, `PlayoffSeriesRepository`, `ScheduledGameRepository` |
| `season/` | `DevelopmentRules`, `DraftRules` | `RegularSeasonScheduler`, `SeasonRules` |
| `service/` | `DraftService`, `OffseasonService`, `PlayerDevelopmentService`, `RookieContractService` | `AutomaticTradeService`, `FreeAgencyService`, `GameService`, `LineupService`, `MarketStateService`, `MatchService`, `PlayerContractService`, `PlayerStatisticsService`, `SeasonInitializer`, `SeasonService`, `StandingsService`, `TradeService` |
| `frontend/src/operations/` | `draft.jsx`, `offseason.jsx` | |
| `src/test/java/com/nbagm/` | `OffseasonRulesTest` | `FreeAgencyRulesTest`, `StandingsServiceTest`, `TradeServiceTest` |
| `scripts/` | `test-offseason.py` | `test-market.py` |
| 문서 | `docs/offseason.md` | `README.md`, `docs/design.md`, `docs/front-office.md` |

`/api/saves/{id}/offseason`은 단계와 이력을 반환하고, `/offseason/draft?year=2019`는 지명 순서와 결과를 반환한다. `/offseason/development?year=2019`와 `/offseason/entrants?year=2019`로 변화와 등록을 조회한다. 이전 시즌 일정·순위·선수 통계·플레이오프 조회에는 `year=2019`를 지정한다.
