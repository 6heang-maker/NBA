import { useState } from 'react'
import { playerName, matchesPlayerName } from '../names/playerNames.js'
import { Help } from '../ui.jsx'
import { DataTable, Feedback, PositionSelect, Rating, RatingDetails, ResourceStatus,
  money, useFeedback, useOperationData } from './common.jsx'

const draftYears = [2019, 2020, 2021]
const statuses = { UNSIGNED: '계약권 보유', SIGNED: '계약 완료', RENOUNCED: '계약권 포기' }

export function historicalPick(player) {
  const facts = player.historical
  if (facts?.historicalDraftPick > 0) {
    return {
      rank: facts.historicalDraftPick,
      text: (facts.historicalDraftRound ? facts.historicalDraftRound + 'R · ' : '') + facts.historicalDraftPick + '순위',
      evidence: facts.historicalDraftYear ? facts.historicalDraftYear + '년 실제 NBA 지명' : '실제 NBA 지명'
    }
  }
  if (facts?.draftBasis === 'COMBINE_AND_DEBUT') {
    return { rank: 61, text: '미지명', evidence: '공식 지명 명단 대조 · 컴바인 및 다음 시즌 출전' }
  }
  return { rank: 62, text: '미확인', evidence: facts?.draftBasis === 'COMBINE_ENTRY_UNCONFIRMED'
    ? '컴바인 참가 · 최종 자격 미확인' : '—' }
}

export function prospectValue(player) {
  const { overall, potential } = player.ratings
  return overall + 0.8 * Math.max(0, potential - overall) + 0.8 * Math.max(0, 24 - player.age)
}

function sortProjections(a, b) {
  return prospectValue(b) - prospectValue(a) || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0)
}

function candidateRows(catalogPlayers, board, year) {
  const candidates = new Map(catalogPlayers.filter(player => player.entryType === 'DRAFT' && player.entryYear === year)
    .map(player => [player.id, player]))
  for (const { player } of board?.prospects ?? []) candidates.set(player.id, player)
  const sorted = [...candidates.values()].sort(sortProjections)
  const projected = new Map((board?.prospects ?? []).map(prospect => [prospect.player.id, prospect.projectedPick]))
  const results = new Map((board?.results ?? []).map(result => [result.player.sourcePlayerId, result]))

  return sorted.map((player, index) => ({
    player, initial: index + 1, current: board?.draftEndedOn ? null : projected.get(player.id),
    result: results.get(player.id), historical: historicalPick(player)
  }))
}

function sortRows(a, b, field) {
  let value = 0
  if (field === 'historical') value = a.historical.rank - b.historical.rank
  if (field === 'overall' || field === 'potential') value = b.player.ratings[field] - a.player.ratings[field]
  if (field === 'age') value = a.player.age - b.player.age
  if (field === 'position') value = a.player.position.localeCompare(b.player.position)
  return value || (a.current ?? a.initial) - (b.current ?? b.initial) || a.initial - b.initial
}

export function DraftPage(props) {
  const { game, club, mutate, busy } = props
  const [selectedYear, setSelectedYear] = useState(null)
  const [sort, setSort] = useState('projected')
  const [search, setSearch] = useState('')
  const [position, setPosition] = useState('')
  const [autoContinue, setAutoContinue] = useState(true)
  const { feedback, act } = useFeedback()
  const offseason = useOperationData(props, '/offseason')
  const year = selectedYear ?? Math.min(game.save.seasonEndYear, 2021)
  const players = useOperationData(props, '/api/players?entryType=DRAFT&entryYear=' + year, false)
  const season = offseason.data?.history.find(entry => entry.completedYear === year)
  const draft = useOperationData(props, season ? '/offseason/draft?year=' + year : null)
  const board = draft.data
  const next = board?.nextPick
  const live = offseason.data?.active?.completedYear === year
  const stage = offseason.data?.stage
  const userTurn = live && stage === 'DRAFT' && next?.ownerTeam === game.save.teamCode
  const manageRights = !game.save.finished && (!live || stage === 'MARKET')
  const rows = candidateRows(players.data ?? [], board, year)
    .filter(({ player }) => (!position || player.position === position) && matchesPlayerName(player, search))
    .sort((a, b) => sortRows(a, b, sort))

  function post(path, body, message = '드래프트를 갱신했습니다.') {
    if (busy) return
    return act(() => mutate('/offseason' + path, { body }), () => message)
  }

  return <div className="ops-stack">
    <section className="panel">
      <h2>드래프트 후보 <Help term="로터리" /></h2>
      <details className="ops-explainer">
        <summary>예상 순위와 실제 지명은 어떻게 정하나요?</summary>
        <p>초기 예상 순위는 종합 능력치에 성장 여지의 80%와 나이 가산점을 더한 순위입니다. 나이 가산점은 24세 미만일 때 1세당 0.8점입니다. 지명이 시작되면 남은 후보의 예상 순위가 갱신됩니다.</p>
        <p>자동 지명은 이 점수에 포지션 수요, 우승 경쟁·리빌딩 방향, 소폭의 변동을 반영합니다. 실제 NBA 지명 순위는 학습과 비교에 쓰는 기록입니다.</p>
      </details>
      <Feedback feedback={feedback} />
      <div className="filters">
        <label>드래프트 연도<select value={year} onChange={event => setSelectedYear(Number(event.target.value))} disabled={busy}>
          {draftYears.map(value => <option value={value} key={value}>{value}년</option>)}
        </select></label>
        <label>선수 검색<input type="search" value={search} placeholder="영어 또는 한국어 이름"
          onChange={event => setSearch(event.target.value)} /></label>
        <PositionSelect value={position} onChange={setPosition} />
        <label>정렬<select value={sort} onChange={event => setSort(event.target.value)}>
          {Object.entries({ historical: '실제 NBA 지명 순위', projected: '게임 예상 지명 순위',
            overall: '종합 능력치', potential: '잠재력', age: '나이', position: '포지션' })
            .map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select></label>
      </div>
      <ResourceStatus {...offseason} />
      <ResourceStatus {...players} />
      <ResourceStatus {...draft} />
      {board ? <p>{next
        ? next.round + '라운드 ' + next.number + '번 · ' + club(next.ownerTeam) + ' 차례' + (userTurn ? ' (내 구단)' : '')
        : board.draftEndedOn ? '지명 완료 · ' + board.results.length + ' / 60명' : '드래프트 예정일 ' + board.draftDay}</p>
        : offseason.data && <p className="muted">지명은 파이널 이후 오프시즌에 진행합니다.</p>}
      {live && <div className="actions">
        {stage === 'PRE_DRAFT' && <button disabled={busy} onClick={() => post('/lottery', undefined, '로터리 결과와 지명 순서를 확정했습니다.')}>
          로터리와 지명 순서 확정
        </button>}
        {stage === 'DRAFT' && <>
          <button className="secondary" disabled={busy || userTurn} onClick={() => post('/draft/advance', { mode: 'TO_USER' })}>내 지명 순서까지</button>
          <button disabled={busy} onClick={() => {
            if (window.confirm('내 구단을 포함해 남은 지명을 모두 자동 진행할까요?')) post('/draft/advance', { mode: 'ALL' })
          }}>남은 지명 전체 자동 진행</button>
        </>}
      </div>}
      {userTurn && <label className="ops-inline">
        <input type="checkbox" checked={autoContinue} onChange={event => setAutoContinue(event.target.checked)} />
        내 지명 후 다음 내 순서까지 진행
      </label>}
      {(players.data || board) && <DataTable label="드래프트 후보" headers={['선수', '포지션', '나이', '종합', '잠재력',
        '실제 NBA 지명', '게임 예상', '게임 내 지명', '확인 근거', '상세', '관리']}
      items={rows.map(({ player, initial, current, result, historical }) => ({
        id: player.id,
        cells: [
          playerName(player.name), player.position, player.age, <Rating value={player.ratings.overall} />,
          <Rating value={player.ratings.potential} />, historical.text,
          current && current !== initial ? <span>{current}순위 <small>초기 {initial}순위</small></span> : initial + '순위',
          result ? result.number + '순위 · ' + club(result.team) : board?.draftEndedOn ? '미지명' : '—',
          historical.evidence, <RatingDetails ratings={player.ratings} />,
          userTurn && !result && <button className="secondary" disabled={busy} onClick={() => post('/draft/pick', {
            pickId: next.id, sourcePlayerId: player.id, autoContinue
          }, playerName(player.name) + ' 선수를 지명했습니다.')}>지명</button>
        ]
      }))} empty="검색 조건에 맞는 후보가 없습니다." />}
    </section>
    {board && <DraftOrder board={board} club={club} teamCode={game.save.teamCode}
      manageRights={manageRights} busy={busy} post={post} />}
  </div>
}

function DraftOrder({ board, club, teamCode, manageRights, busy, post }) {
  const byNumber = new Map(board.results.map(result => [result.number, result]))
  return <section className="panel">
    <h2>게임 지명 순서 및 신인 계약 <Help term="신인 계약" /></h2>
    <DataTable label="게임 지명 순서 및 신인 계약" headers={['순위', '라운드', '원소유 구단', '지명 구단', '지명 선수', '계약 상태', '계약 조건', '관리']}
      items={board.order.map(pick => {
        const result = byNumber.get(pick.number)
        return {
          id: pick.id,
          className: pick.id === board.nextPick?.id ? 'ops-highlight' : undefined,
          cells: [
            pick.number ?? '미정', pick.round, club(pick.originalTeam), club(pick.ownerTeam),
            result ? playerName(result.player.name) : null, result ? statuses[result.status] : null,
            result ? money(result.annualSalary) + '/년 · ' + result.years + '년' : null,
            result?.status === 'UNSIGNED' && result.team === teamCode && manageRights && <div className="actions">
              <button className="secondary" disabled={busy} onClick={() => post('/rights/' + result.id + '/sign',
                undefined, '신인 계약을 완료했습니다.')}>신인 계약</button>
              <button className="secondary" disabled={busy} onClick={() => {
                if (window.confirm(playerName(result.player.name) + ' 선수의 계약권을 포기할까요?')) {
                  post('/rights/' + result.id + '/renounce', undefined, '계약권을 포기했습니다.')
                }
              }}>포기</button>
            </div>
          ]
        }
      })} />
  </section>
}
