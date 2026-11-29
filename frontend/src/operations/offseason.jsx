import { useState } from 'react'
import { Link } from 'react-router-dom'
import { playerName, matchesPlayerName } from '../names/playerNames.js'
import { Help } from '../ui.jsx'
import { activityLabels, DataTable, Feedback, money, Rating, RatingDetails, ResourceStatus,
  useFeedback, useOperationData } from './common.jsx'

const stages = {
  IN_SEASON: '시즌 진행 중', READY_TO_BEGIN: '파이널 종료 · 오프시즌 시작 가능',
  PRE_DRAFT: '로터리 대기', DRAFT: '드래프트 진행 중', MARKET: '계약 및 개막 준비',
  FINAL_SEASON: '마지막 시즌 종료'
}

function describePreparation(result, teamCode, operation) {
  if (result.stage === 'IN_SEASON') return `${result.gameDate}에 새 시즌을 개막했습니다.`
  const user = result.clubs.find(team => team.teamCode === teamCode)
  if (result.canStart) return '모든 구단이 개막 조건을 충족했습니다. 다음 시즌을 시작할 수 있습니다.'
  if (operation === 'user' && user?.ready) return '내 구단이 개막 조건을 충족했습니다.'
  if (operation === 'cpu') return '컴퓨터 구단의 개막 준비를 진행했습니다. 구단별 상태를 확인하세요.'
  return user && !user.ready ? '내 구단의 남은 개막 조건을 확인하세요.' : '구단별 남은 개막 조건을 확인하세요.'
}

export function OffseasonPage(props) {
  const { game, club, mutate, busy } = props
  const state = useOperationData(props, '/offseason')
  const [year, setYear] = useState(null)
  const [changes, setChanges] = useState([])
  const { feedback, act } = useFeedback()
  const current = state.data
  const teamCode = game.save.teamCode
  const user = current?.clubs.find(team => team.teamCode === teamCode)
  const record = current?.history.find(item => item.completedYear === year) ?? current?.history[0]
  const market = current?.stage === 'MARKET'

  function run(path, operation, confirmation) {
    if (busy || (confirmation && !window.confirm(confirmation))) return
    act(async () => {
      const result = await mutate('/offseason' + path)
      setChanges(result.changes ?? [])
      if (operation === 'begin') setYear(result.seasonEndYear)
      return result
    }, result => operation === 'begin' ? '선수 성장과 계약 만료를 반영했습니다.' : describePreparation(result, teamCode, operation))
  }

  return <div className="ops-stack">
    <section className="panel">
      <h2>현재 오프시즌 <Help term="오프시즌" /></h2>
      <ResourceStatus {...state} />
      {current && <p>{current.gameDate} · {stages[current.stage]}</p>}
      <Feedback feedback={feedback} />
      <div className="actions">
        {current?.stage === 'READY_TO_BEGIN' && <button className="primary" disabled={busy}
          onClick={() => run('', 'begin')}>오프시즌 시작</button>}
        {['PRE_DRAFT', 'DRAFT'].includes(current?.stage) && <Link className="button primary" to="/draft">드래프트 열기</Link>}
        {current?.stage === 'FINAL_SEASON' && <Link className="button" to="/final">최종 결과 보기</Link>}
      </div>
      {market && <>
        <div className="ops-budget">
          <strong>{club(teamCode)} 개막 준비</strong>
          {user && <>
            <p>소속 선수 {user.budget.rosterSize}명 · {user.playersNeeded ? `최소 ${user.playersNeeded}명 추가 필요` : '최소 인원 충족'}
              {' · 남은 샐러리캡 '}{money(user.budget.capRoom)}</p>
            <p>부족한 포지션 {user.missingPositions.join(' · ') || '없음'}</p>
            {user.issues.length > 0 && <ul>{user.issues.map(issue => <li key={issue}>{issue}</li>)}</ul>}
          </>}
        </div>
        <p className="muted">구단당 10~15명과 하드캡을 지켜야 합니다. 다음 시즌 시작을 누르면 먼저 컴퓨터 구단을 보충합니다.</p>
        <div className="actions">
          <button disabled={busy} onClick={() => run('/prepare-user', 'user',
            '내 구단의 선수 부족을 해결하기 위해 자동 영입과 필요한 계약 정리를 허용할까요?')}>부족한 선수 자동 영입</button>
          <button disabled={busy} onClick={() => run('/prepare?includeUser=true', 'all',
            '전 구단의 개막 준비를 진행할까요? 내 구단의 자동 영입과 필요한 계약 정리도 허용합니다.')}>개막 준비 자동 완료</button>
          <button disabled={busy} onClick={() => run('/prepare?includeUser=false', 'cpu')}>컴퓨터 구단 준비</button>
          <button className="primary" disabled={busy} onClick={() => run('/start-next', 'start')}>다음 시즌 시작</button>
        </div>
        <div className="ops-route-links">
          <Link to="/fa">FA 영입</Link><Link to="/draft">신인 계약</Link><Link to="/lineup">선발과 출전 시간</Link><Link to="/finances">계약과 샐러리캡</Link>
        </div>
      </>}
    </section>
    {changes.length > 0 && <PreparationChanges changes={changes} teamCode={teamCode} club={club} />}
    {market && <Readiness teams={current.clubs} teamCode={teamCode} club={club} />}
    {record && <section className="panel">
      <h2>오프시즌 기록</h2>
      {current.history.length > 1 && <div className="filters"><label>완료한 시즌
        <select value={record.completedYear} onChange={event => setYear(Number(event.target.value))}>
          {current.history.map(item => <option key={item.completedYear} value={item.completedYear}>
            {item.completedYear - 1}–{String(item.completedYear).slice(-2)}
          </option>)}
        </select>
      </label></div>}
      <p>{record.completedYear}년 우승 {club(record.championTeam)} · 파이널 종료 {record.finalsEndedOn}
        {' · 드래프트 '}{record.draftDay}</p>
      {(record.nextSeasonOpenedOn || current.active?.completedYear === record.completedYear) &&
        <p>다음 시즌 개막 {record.nextSeasonOpenedOn || current.plannedOpening}</p>}
      {record.draftEndedOn && <Entrants key={'entrants-' + record.completedYear} props={props} year={record.completedYear} />}
      <Development key={'development-' + record.completedYear} props={props} year={record.completedYear} />
    </section>}
  </div>
}

function Readiness({ teams, teamCode, club }) {
  return <section className="panel">
    <details open={teams.every(team => team.ready)}>
      <summary>구단별 개막 상태 · {teams.filter(team => team.ready).length} / {teams.length}개 구단 준비 완료</summary>
      <DataTable label="구단별 개막 상태" headers={['구단', '선수', '연봉', '예약 연봉', '남은 캡', '준비 상태']}
        items={[...teams].sort((a, b) => Number(b.teamCode === teamCode) - Number(a.teamCode === teamCode)
          || Number(a.ready) - Number(b.ready) || a.teamCode.localeCompare(b.teamCode)).map(team => ({
          id: team.teamCode, className: team.ready ? undefined : 'ops-highlight', cells: [
            club(team.teamCode), team.budget.rosterSize, money(team.budget.payroll), money(team.budget.reservedSalary),
            money(team.budget.capRoom), team.ready ? '준비 완료' : team.issues.join(' ')
          ]
        }))} />
    </details>
  </section>
}

function PreparationChanges({ changes, teamCode, club }) {
  const own = changes.filter(change => change.teamCode === teamCode)
  const cpu = changes.filter(change => change.teamCode !== teamCode)
  const table = (rows, label) => <DataTable label={label} headers={['구단', '거래', '선수', '연봉', '계약 만료']}
    items={rows.map(change => ({ id: change.id, cells: [club(change.teamCode),
      change.replacement ? activityLabels.REPLACEMENT : activityLabels[change.kind], playerName(change.playerName),
      money(change.annualSalary), change.contractEndYear + '년'
    ] }))} />
  return <section className="panel">
    <h2>최근 자동 구성 결과</h2>
    {own.length ? table(own, '내 구단 자동 구성 결과') : <p className="muted">이번 작업에서 내 구단의 계약 변경은 없었습니다.</p>}
    {cpu.length > 0 && <details><summary>컴퓨터 구단 거래 {cpu.length}건</summary>{table(cpu, '컴퓨터 구단 자동 구성 결과')}</details>}
  </section>
}

function Entrants({ props, year }) {
  const [open, setOpen] = useState(false)
  const [search, setSearch] = useState('')
  const resource = useOperationData(props, open ? '/offseason/entrants?year=' + year : null)
  const { undrafted = [], debut = [] } = resource.data ?? {}
  return <details className="ops-record" onToggle={event => setOpen(event.currentTarget.open)}>
    <summary>미지명 FA 및 신규 진입 선수</summary>
    <ResourceStatus {...resource} />
    {resource.data && <>
      <p>미지명 FA {undrafted.length}명 · 신규 진입 {debut.length}명</p>
      <div className="filters"><label>선수 검색<input type="search" value={search} onChange={event => setSearch(event.target.value)}
        placeholder="영어 또는 한국어 이름" /></label></div>
      <DataTable label="미지명 FA 및 신규 진입 선수" headers={['유형', '선수', '포지션', '종합', '잠재력', '소속', '상세']}
        items={[['미지명', undrafted], ['신규 진입', debut]].flatMap(([kind, players]) => players
          .filter(player => matchesPlayerName(player.name, search)).map(player => ({ id: player.id, cells: [
            kind, playerName(player.name), player.position, <Rating value={player.ratings.overall} />,
            <Rating value={player.ratings.potential} />, player.teamCode ? props.club(player.teamCode) : '미소속',
            <RatingDetails ratings={player.ratings} />
          ] })))} />
    </>}
  </details>
}

function Development({ props, year }) {
  const [open, setOpen] = useState(false)
  const [search, setSearch] = useState('')
  const [filter, setFilter] = useState('')
  const resource = useOperationData(props, open ? '/offseason/development?year=' + year : null, false)
  return <details className="ops-record" onToggle={event => setOpen(event.currentTarget.open)}>
    <summary>선수 성장 · 은퇴 · 계약 기록</summary>
    <ResourceStatus {...resource} />
    {resource.data && <>
      <div className="filters">
        <label>선수 검색<input type="search" value={search} onChange={event => setSearch(event.target.value)}
          placeholder="영어 또는 한국어 이름" /></label>
        <label>유형<select value={filter} onChange={event => setFilter(event.target.value)}>
          <option value="">전체</option><option value="retired">은퇴</option><option value="contractExpired">계약 만료</option>
          <option value="extensionApplied">재계약</option>
        </select></label>
      </div>
      <DataTable label="선수 성장 기록" headers={['선수', '이전 구단', '나이', '종합', '잠재력', '시즌 출전(분)', '시즌 득점', '계약', '상세']}
        items={resource.data.filter(change => (!filter || change[filter]) && matchesPlayerName(change.name, search))
          .map(change => ({ id: change.playerId, cells: [
            playerName(change.name), change.previousTeam && props.club(change.previousTeam), `${change.oldAge} → ${change.age}`,
            `${change.oldRatings.overall} → ${change.newRatings.overall}`, `${change.oldRatings.potential} → ${change.newRatings.potential}`,
            Math.round(change.regularSeconds / 60), change.regularPoints, contractStatus(change),
            <RatingDetails ratings={change.newRatings} previous={change.oldRatings} />
          ] }))} />
    </>}
  </details>
}

function contractStatus(change) {
  if (change.retired) return '은퇴 · 계약 종료'
  if (change.contractExpired) return '만료 · FA'
  if (change.extensionApplied) return `연장 · ${money(change.newSalary)} · ${change.newContractEndYear}년`
  return '유지'
}
