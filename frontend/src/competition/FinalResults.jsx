import { useState } from 'react'
import { matchesName, playerName } from '../names/playerNames.js'
import { decimal, EmptyRow, percentage, seasonLabel, Table, useResource } from './common.jsx'

const contractStatus = { UNSIGNED: '계약권 보유', SIGNED: '계약 완료', RENOUNCED: '계약권 포기' }
const currency = new Intl.NumberFormat('ko-KR', {
  style: 'currency',
  currency: 'USD',
  maximumFractionDigits: 0,
})

function ArchiveTable({ title, columns, rows }) {
  return (
    <Table headings={columns} label={title}>
      {rows.length
        ? rows.map(([key, ...cells]) => (
            <tr key={key}>{cells.map((cell, index) => <td key={columns[index]}>{cell ?? '—'}</td>)}</tr>
          ))
        : <EmptyRow span={columns.length} />}
    </Table>
  )
}

function ArchiveSection({ title, columns, rows }) {
  return (
    <details className="panel">
      <summary>{title}</summary>
      <ArchiveTable title={title} columns={columns} rows={rows} />
    </details>
  )
}

function TradeAssets({ assets, club }) {
  return (
    <ul>
      {assets.map(asset => (
        <li key={`${asset.assetKind}-${asset.assetId}-${asset.toTeam}`}>
          {asset.playerName
            ? playerName(asset.playerName)
            : `${asset.draftYear}년 ${asset.draftRound}라운드 지명권 (${club(asset.originalTeam)})`}
          {' → '}{club(asset.toTeam)}
        </li>
      ))}
    </ul>
  )
}

function FinalArchive({ summary, club }) {
  const [search, setSearch] = useState('')
  const query = search.trim()
  const matchesPlayer = player => matchesName(player, query)
  const roster = summary.roster.filter(matchesPlayer)
  const trades = summary.trades.filter(trade =>
    !query || trade.assets.some(asset => asset.playerName && matchesPlayer(asset.playerName)),
  )
  const signings = summary.signings.filter(signing => matchesPlayer(signing.playerName))
  const retired = summary.retired.filter(player => matchesPlayer(player.playerName))

  return (
    <>
      <section className="panel" aria-labelledby="final-team">
        <h2 id="final-team">{club(summary.teamCode)}</h2>
        <p className="muted">시뮬레이션 종료 {summary.endDate}</p>
        <dl className="filters">
          <div><dt>전체 전적</dt><dd>{summary.wins}승 {summary.losses}패</dd></div>
          <div><dt>전체 승률</dt><dd>{percentage(summary.winPercentage)}</dd></div>
          <div><dt>플레이오프 진출</dt><dd>{summary.playoffAppearances}회</dd></div>
          <div><dt>NBA 우승</dt><dd>{summary.titles}회</dd></div>
        </dl>
        <ArchiveTable
          title="시즌별 최종 결과"
          columns={['시즌', '우승 구단', '내 구단 전적', '순위', '플레이오프']}
          rows={summary.seasons.map(({ year, standing, champion, madePlayoffs }) => [
            year, seasonLabel(year), club(champion), `${standing.wins}승 ${standing.losses}패`,
            `${standing.conference === 'EAST' ? '동부' : '서부'} ${standing.rank}위`, madePlayoffs ? '진출' : '탈락',
          ])}
        />
      </section>
      <div className="filters">
        <label>
          최종 기록에서 선수 검색
          <input
            type="search"
            value={search}
            onChange={event => setSearch(event.target.value)}
            placeholder="영어 또는 한국어 이름"
          />
        </label>
      </div>
      <ArchiveSection
        title="시즌별 내 구단 주요 선수"
        columns={['시즌', '선수', '경기', '평균 득점', '평균 리바운드', '평균 어시스트']}
        rows={summary.seasons.flatMap(({ year, leaders }) => leaders.filter(matchesPlayer).map(player => [
          `${year}-${player.playerId}`, seasonLabel(year), playerName(player), player.games,
          decimal(player.pointsPerGame), decimal(player.reboundsPerGame), decimal(player.assistsPerGame),
        ]))}
      />
      <ArchiveSection
        title={`최종 선수단 (${roster.length}명)`}
        columns={['선수', '포지션', '나이', '종합', '연봉', '계약 종료']}
        rows={roster.map(player => [
          player.id, playerName(player), player.position, player.age,
          player.ratings.overall, currency.format(player.salary), player.contractEndYear,
        ])}
      />
      <ArchiveSection
        title={`리그 트레이드 (${trades.length}건)`}
        columns={['날짜', '구단', '이동 자산']}
        rows={trades.map(trade => [
          trade.id, trade.gameDate, `${club(trade.firstTeam)} ↔ ${club(trade.secondTeam)}`,
          <TradeAssets assets={trade.assets} club={club} />,
        ])}
      />
      {summary.drafts.map(draft => {
        const picks = draft.picks.filter(pick => matchesPlayer(pick.player))
        return (
          <ArchiveSection
            key={draft.year}
            title={`${draft.year}년 드래프트 (${picks.length}명)`}
            columns={['순번', '지명 구단', '원래 지명권', '선수', '계약 상태']}
            rows={picks.map(pick => [
              pick.id, pick.number, club(pick.team), club(pick.originalTeam),
              playerName(pick.player), contractStatus[pick.status],
            ])}
          />
        )
      })}
      <ArchiveSection
        title={`FA 영입 (${signings.length}건)`}
        columns={['날짜', '구단', '선수', '연봉', '기간']}
        rows={signings.map(signing => [
          `${signing.date}-${signing.teamCode}-${signing.playerName}`, signing.date, club(signing.teamCode),
          playerName(signing.playerName), currency.format(signing.annualSalary), `${signing.years}년`,
        ])}
      />
      <ArchiveSection
        title={`은퇴 선수 (${retired.length}명)`}
        columns={['시즌', '선수', '나이', '마지막 구단', '종합', '정규시즌 득점']}
        rows={retired.map(player => [
          `${player.year}-${player.playerName}`, seasonLabel(player.year), playerName(player.playerName), player.age,
          player.lastTeam ? club(player.lastTeam) : '—', player.overall, player.points,
        ])}
      />
    </>
  )
}

export function FinalResultsPage({ game, api, club, revision }) {
  const save = game?.save
  const available = Boolean(save?.id && save.finished)
  const [retry, setRetry] = useState(0)
  const result = useResource(api, available ? '/season/final-results' : null, `${save?.id}-${revision}-${retry}`)

  return (
    <>
      {!available && (
        <p className="notice">{save ? '2021–22 파이널을 마치면 최종 결과가 열립니다.' : '게임 저장을 먼저 선택하세요.'}</p>
      )}
      {available && !result.data && !result.error && <p className="notice" role="status">최종 결과를 불러오는 중입니다.</p>}
      {available && result.error && (
        <div className="panel">
          <p className="error" role="alert">{result.error}</p>
          <button type="button" onClick={() => setRetry(count => count + 1)}>다시 불러오기</button>
        </div>
      )}
      {available && result.data && <FinalArchive summary={result.data} club={club} />}
    </>
  )
}
