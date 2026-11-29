import { useEffect, useRef, useState } from 'react'
import { playerName, matchesPlayerName } from '../names/playerNames.js'
import { Help } from '../ui.jsx'
import {
  DataTable, Feedback, PositionSelect, Rating, RatingDetails, ResourceStatus, TransactionHistory,
  money, useFeedback, useOperationData
} from './common.jsx'

const directions = { CONTEND: '우승 경쟁', BALANCED: '균형 운영', REBUILD: '리빌딩' }
const offerStatuses = { ACTIVE: '제안 중', CANCELLED: '취소', WON: '계약 성립', LOST: '미선택', REJECTED: '조건 미충족' }

function ContractDialog({ terms, busy, onClose, onSave }) {
  const dialog = useRef(null)
  const [salary, setSalary] = useState(terms.salary)
  const [years, setYears] = useState(terms.years)
  const [error, setError] = useState('')
  const maximum = Math.max(0, terms.futureRooms ? Math.min(...terms.futureRooms.slice(0, years)) : terms.maximum)

  useEffect(() => { dialog.current.showModal() }, [])

  async function submit(event) {
    event.preventDefault()
    if (busy) return
    setError('')
    try {
      await onSave({ annualSalary: Number(salary), years })
      onClose()
    } catch (failure) {
      setError(failure.message)
    }
  }

  return (
    <dialog ref={dialog} className="ops-contract" onCancel={event => {
      event.preventDefault()
      if (!busy) onClose()
    }}>
      <form onSubmit={submit}>
        <h2>{playerName(terms.name)}</h2>
        <p>{terms.mode === 'renew' ? '재계약 · 현재 계약 만료 후 적용' : 'FA 제안 · 첫 제안 3일 후 결정'}</p>
        <p className="muted">최소 {money(terms.minimum)} · 최대 {money(maximum)}</p>
        <div className="filters">
          <label>연봉 ($)
            <input autoFocus type="number" required value={salary} min={terms.minimum} max={maximum}
              step={1} onChange={event => setSalary(event.target.value)} disabled={busy} />
          </label>
          <label>계약 기간
            <select value={years} onChange={event => setYears(Number(event.target.value))} disabled={busy}>
              {[1, 2, 3, 4].map(value => <option key={value} value={value}>{value}년</option>)}
            </select>
          </label>
        </div>
        {error && <p className="error" role="alert">{error}</p>}
        <div className="actions">
          <button disabled={busy || maximum < terms.minimum}>제안 저장</button>
          <button type="button" className="secondary" disabled={busy} onClick={onClose}>닫기</button>
        </div>
      </form>
    </dialog>
  )
}

function CapSummary({ budget }) {
  const values = [
    ['샐러리캡', money(budget.salaryCap)], ['현재 연봉', money(budget.payroll)],
    ['예약 연봉', money(budget.reservedSalary)], ['남은 샐러리캡', money(budget.capRoom)],
    ['선수단', budget.rosterSize + '명 · 예약 ' + budget.reservedSlots + '자리']
  ]
  return <dl className="ops-budget">{values.map(([label, value]) => (
    <div key={label}><dt>{label}</dt><dd>{value}</dd></div>
  ))}</dl>
}

export function FinancesPage(props) {
  const { game, finances, club, mutate, busy } = props
  const { feedback, setFeedback, act } = useFeedback()
  const [terms, setTerms] = useState(null)
  const [search, setSearch] = useState('')
  const [sort, setSort] = useState('salary')
  const own = finances?.teams.find(team => team.teamCode === finances.controlledTeam)
  if (!own) return <p className="muted">재정 정보를 불러오는 중입니다.</p>
  const rosterOrder = {
    salary: (a, b) => b.salary - a.salary,
    affordable: (a, b) => a.salary - b.salary,
    contractEndYear: (a, b) => b.contractEndYear - a.contractEndYear,
    overall: (a, b) => b.ratings.overall - a.ratings.overall,
    name: (a, b) => playerName(a).localeCompare(playerName(b))
  }
  const roster = finances.roster.filter(({ player }) => matchesPlayerName(player, search))
    .sort((a, b) => rosterOrder[sort](a.player, b.player) || rosterOrder.name(a.player, b.player))
  const finished = game.save.finished
  const proof = { VERIFIED: '확인', GAME_ESTIMATE: '추정' }

  async function release(player) {
    if (busy || !window.confirm(playerName(player.name) + ' 선수를 방출하고 계약을 종료할까요?')) return
    await act(() => mutate('/market/roster/' + player.id + '/release'),
      () => playerName(player.name) + ' 선수가 FA 시장으로 이동했습니다.')
  }

  return (
    <div className="ops-stack">
      <Feedback feedback={feedback} />
      <section className="panel">
        <h2>{club(finances.controlledTeam)} 재정 <Help term="샐러리캡" /></h2>
        <CapSummary budget={own.budget} />
        <details>
          <summary>향후 확정 연봉</summary>
          <DataTable label="향후 확정 연봉" headers={['시즌 종료 연도', '확정 연봉', '남은 샐러리캡']}
            items={own.future.map(year => ({
              id: year.seasonEndYear, cells: [year.seasonEndYear, money(year.committedPayroll), money(year.capRoom)]
            }))} />
        </details>
      </section>
      <section className="panel">
        <h2>선수 계약 <Help term="계약 만료" /></h2>
        <div className="filters">
          <label>선수 검색<input type="search" value={search} onChange={event => setSearch(event.target.value)}
            placeholder="영어 또는 한국어 이름" /></label>
          <label>정렬<select value={sort} onChange={event => setSort(event.target.value)}>
            <option value="salary">높은 연봉순</option><option value="affordable">낮은 연봉순</option>
            <option value="overall">종합 능력치</option><option value="contractEndYear">만료 연도</option><option value="name">이름</option>
          </select></label>
        </div>
        <DataTable label="선수 계약" headers={['선수', '포지션', '종합', '연봉', '개막 계약 근거', '만료 및 남은 기간', '예약 재계약', '관리']}
          items={roster.map(({ player, remainingYears, minimumRenewalSalary }) => ({
            id: player.id,
            cells: [
              <>{playerName(player)}<RatingDetails ratings={player.ratings} /></>, player.position,
              <Rating value={player.ratings.overall} />, money(player.salary),
              player.openingSalaryBasis || player.openingEndBasis || player.originalSalary
                ? <>{player.originalSalary ? <div>{money(player.originalSalary)}</div> : null}
                  <small>연봉 {proof[player.openingSalaryBasis] ?? '—'} · 만료 {proof[player.openingEndBasis] ?? '—'}</small></> : null,
              player.contractEndYear + '년 · ' + remainingYears + '년 남음', player.extension
                ? player.extension.startYear + '–' + player.extension.endYear + ' · ' + money(player.extension.annualSalary) + '/년' : null,
              !finished && <div className="actions">
                {remainingYears === 1 && !player.extension && (
                  <button className="secondary" disabled={busy} onClick={() => setTerms({
                    mode: 'renew', name: player.name, playerId: player.id, salary: minimumRenewalSalary,
                    minimum: minimumRenewalSalary, years: 1, futureRooms: own.future.map(year => year.capRoom)
                  })}>재계약</button>
                )}
                <button className="secondary" disabled={busy} onClick={() => release(player)}>방출</button>
              </div>
            ]
          }))} />
      </section>
      <section className="panel">
        <h2>보유 드래프트 지명권 <Help term="드래프트 지명권" /></h2>
        <DataTable label="보유 드래프트 지명권" headers={['연도', '라운드', '원소유 구단', '확정 순위']}
          items={finances.ownedPicks.map(pick => ({
            id: [pick.year, pick.round, pick.originalTeam].join('-'),
            cells: [pick.year, pick.round, club(pick.originalTeam), pick.number ?? '미정']
          }))} empty="보유한 지명권이 없습니다." />
      </section>
      <section className="panel">
        <details>
          <summary>리그 구단별 재정</summary>
          <DataTable label="리그 구단별 재정" headers={['구단', '연봉', '샐러리캡', '예약 연봉', '남은 캡', '인원 / 예약']}
            items={finances.teams.map(({ teamCode, budget }) => ({
              id: teamCode,
              cells: [club(teamCode), money(budget.payroll), money(budget.salaryCap), money(budget.reservedSalary),
                money(budget.capRoom), budget.rosterSize + ' / ' + budget.reservedSlots]
            }))} />
        </details>
      </section>
      <TransactionHistory {...props} />
      {terms && <ContractDialog terms={terms} busy={busy} onClose={() => setTerms(null)} onSave={async offer => {
        await mutate('/market/roster/' + terms.playerId + '/renew', { body: offer })
        setFeedback({ message: playerName(terms.name) + ' 선수의 다음 계약을 예약했습니다.' })
      }} />}
    </div>
  )
}

function OfferDetails({ contest, closed, club }) {
  return <details>
    <summary>{closed
      ? contest.resolvedOn + ' · ' + playerName(contest.playerName) + ' · ' + (contest.winnerTeam ? club(contest.winnerTeam) + ' 영입' : 'FA 잔류')
      : contest.closesOn + ' 종료 · 제안 ' + contest.offers.filter(offer => offer.status === 'ACTIVE').length + '건'}
    </summary>
    <ul className="ops-list">{contest.offers.map(offer => (
      <li key={offer.teamCode}>
        {club(offer.teamCode)} · {money(offer.annualSalary)}/년 · {offer.years}년 · {offerStatuses[offer.status]}
        {offer.decisionReason ? ' · ' + offer.decisionReason : ''}
      </li>
    ))}</ul>
  </details>
}

export function FreeAgentsPage(props) {
  const { game, club, mutate, busy } = props
  const [terms, setTerms] = useState(null)
  const [search, setSearch] = useState('')
  const [sort, setSort] = useState('OVERALL')
  const [position, setPosition] = useState('')
  const { feedback, setFeedback, act } = useFeedback()
  const params = new URLSearchParams({ sort: sort === 'SALARY_DESC' ? 'SALARY' : sort, position })
  const board = useOperationData(props, '/market/free-agents?' + params)
  const { data } = board
  const matches = data?.players.filter(({ player }) => matchesPlayerName(player, search)) ?? []
  const resolved = data?.results.filter(contest => matchesPlayerName(contest.playerName, search)) ?? []
  if (sort === 'SALARY_DESC') matches.sort((a, b) => b.minimumSalary - a.minimumSalary)

  function actions(entry) {
    const { player, minimumSalary, contest } = entry
    const active = contest?.offers.find(offer => offer.teamCode === game.save.teamCode && offer.status === 'ACTIVE')
    const { budget } = data
    return <div className="actions">
      <button className="secondary" disabled={busy || !data.acceptingOffers || !active &&
        (budget.openSlots <= 0 || budget.capRoom < minimumSalary)}
      onClick={() => setTerms({ mode: 'offer', name: player.name, playerId: player.id, minimum: minimumSalary,
        maximum: budget.capRoom + (active?.annualSalary ?? 0), salary: active?.annualSalary ?? minimumSalary,
        years: active?.years ?? 2 })}>{active ? '제안 수정' : '계약 제안'}</button>
      {active && <button className="secondary" disabled={busy} onClick={() => act(() => mutate(
        '/market/free-agents/' + player.id + '/offer', { method: 'DELETE' }
      ), () => playerName(player.name) + ' 선수에게 낸 제안을 취소했습니다.')}>취소</button>}
    </div>
  }

  return <div className="ops-stack">
    <Feedback feedback={feedback} />
    <section className="panel">
      <h2>자유계약선수 <Help term="FA" /></h2>
      {data && <p>남은 캡 {money(data.budget.capRoom)} · 영입 가능 {data.budget.openSlots}명 · 예약 {data.budget.reservedSlots}자리
        {!data.acceptingOffers && ' · 계약 제안은 현재 닫혀 있습니다.'}</p>}
      <div className="filters">
        <PositionSelect value={position} onChange={setPosition} />
        <label>선수 검색<input type="search" placeholder="영어 또는 한국어 이름" value={search}
          onChange={event => setSearch(event.target.value)} /></label>
        <label>정렬<select value={sort} onChange={event => setSort(event.target.value)}>
          {Object.entries({ OVERALL: '종합 능력치', POTENTIAL: '잠재력', AGE: '나이', SALARY: '낮은 희망 연봉순',
            SALARY_DESC: '높은 희망 연봉순', NAME: '이름' })
            .map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select></label>
      </div>
      <ResourceStatus {...board} />
      {data && <DataTable label="자유계약선수" headers={['선수', '포지션', '나이', '종합', '잠재력', '최소 희망 연봉', '계약 경쟁', '상세', '관리']}
        items={matches.map(entry => {
          const { player, minimumSalary, contest } = entry
          return { id: player.id, cells: [playerName(player.name), player.position, player.age,
            <Rating value={player.ratings.overall} />, <Rating value={player.ratings.potential} />, money(minimumSalary),
            contest ? <OfferDetails contest={contest} club={club} /> : '첫 제안부터 3일',
            <RatingDetails ratings={player.ratings} />, actions(entry)] }
        })} empty="검색 조건에 맞는 FA가 없습니다." />}
    </section>
    {data && <section className="panel">
      <details>
        <summary>종료된 계약 경쟁 {resolved.length}건</summary>
        {resolved.length === 0 && <p className="muted">해당하는 종료 계약 경쟁이 없습니다.</p>}
        {resolved.map(contest => <OfferDetails key={contest.id} contest={contest} club={club} closed />)}
      </details>
    </section>}
    {terms && <ContractDialog terms={terms} busy={busy} onClose={() => setTerms(null)} onSave={async offer => {
      const result = await mutate('/market/free-agents/' + terms.playerId + '/offer', { method: 'PUT', body: offer })
      setFeedback({ message: '제안을 저장했습니다. 경쟁 종료일은 ' + result.closesOn + '입니다.' })
    }} />}
  </div>
}

const emptySelections = () => ({
  outgoing: { playerIds: [], pickIds: [] }, incoming: { playerIds: [], pickIds: [] }
})

function selectedAssets(club, selection) {
  return {
    players: club.players.filter(asset => selection.playerIds.includes(asset.player.id)),
    picks: club.picks.filter(asset => selection.pickIds.includes(asset.id))
  }
}

function projectClub(club, sent, received) {
  const payroll = assets => assets.players.reduce((total, asset) => total + asset.player.salary, 0)
  const value = (assets, side) => [...assets.players, ...assets.picks].reduce((sum, asset) => sum + asset[side], 0)
  const projected = { ...club.budget,
    payroll: club.budget.payroll + payroll(received) - payroll(sent),
    rosterSize: club.budget.rosterSize + received.players.length - sent.players.length }
  projected.capRoom = projected.salaryCap - projected.payroll - projected.reservedSalary
  return {
    teamCode: club.teamCode, projected,
    sentValue: value(sent, 'ownerValue'), receivedValue: value(received, 'partnerValue')
  }
}

function TradeClub({ team, side, club, selected, change, disabled }) {
  const [search, setSearch] = useState('')
  const [sort, setSort] = useState('salary')
  const order = {
    salary: (a, b) => b.player.salary - a.player.salary,
    affordable: (a, b) => a.player.salary - b.player.salary,
    overall: (a, b) => b.player.ratings.overall - a.player.ratings.overall,
    value: (a, b) => b.ownerValue - a.ownerValue
  }
  const players = team.players.filter(({ player }) => matchesPlayerName(player, search)).sort(order[sort])

  function choice(asset, kind, id, description) {
    return <label className="ops-choice" key={id}>
      <input type="checkbox" checked={selected[kind].includes(id)} disabled={disabled || asset.unavailable}
        onChange={() => change(side, kind, id)} />
      <span>{description}
        <small>{asset.unavailable ? '거래 불가' : '소유 구단 ' + asset.ownerValue.toFixed(1) + ' · 상대 ' + asset.partnerValue.toFixed(1)}</small>
      </span>
    </label>
  }

  return <section className="ops-trade-side">
    <h3>{club(team.teamCode)} · {directions[team.direction]}</h3>
    <details open>
      <summary>선수 {team.players.length}명</summary>
      <div className="filters">
        <label>선수 검색<input type="search" value={search} onChange={event => setSearch(event.target.value)}
          placeholder="영어 또는 한국어 이름" /></label>
        <label>정렬<select value={sort} onChange={event => setSort(event.target.value)}>
          <option value="salary">높은 연봉순</option><option value="affordable">낮은 연봉순</option>
          <option value="overall">종합 능력치</option><option value="value">구단 평가 가치</option>
        </select></label>
      </div>
      {players.length === 0 && <p className="muted">검색 조건에 맞는 선수가 없습니다.</p>}
      {players.map(asset => {
        const { player } = asset
        return <div className="ops-asset-row" key={player.id}>
          {choice(asset, 'playerIds', player.id, <>
            <strong>{playerName(player)}</strong> · {player.position} · {player.age}세
            <small>종합 {player.ratings.overall} · 잠재력 {player.ratings.potential} · {money(player.salary)}
              {' · ' + player.contractEndYear + '년 만료'}</small>
          </>)}
          <RatingDetails ratings={player.ratings} />
        </div>
      })}
    </details>
    <details open>
      <summary>지명권 {team.picks.length}개</summary>
      {team.picks.map(pick => choice(pick, 'pickIds', pick.id, pick.draftYear + '년 ' + pick.draftRound + 'R · 원소유 '
        + club(pick.originalTeam) + ' · 예상 ' + pick.projectedPick + '순위'))}
    </details>
  </section>
}

function TradeForm({ options, club, mutate, busy }) {
  const [selected, setSelected] = useState(emptySelections)
  const [preview, setPreview] = useState(null)
  const { feedback, setFeedback, act } = useFeedback()
  const { controlled, partner } = options
  const outgoing = selectedAssets(controlled, selected.outgoing)
  const incoming = selectedAssets(partner, selected.incoming)
  const summaries = [preview?.first ?? projectClub(controlled, outgoing, incoming),
    preview?.second ?? projectClub(partner, incoming, outgoing)]

  function change(side, kind, id) {
    setPreview(null)
    setFeedback(null)
    setSelected(current => {
      const ids = current[side][kind]
      return { ...current, [side]: { ...current[side], [kind]: ids.includes(id) ? ids.filter(value => value !== id) : [...ids, id] } }
    })
  }

  async function check(submit) {
    if (busy) return
    await act(async () => {
      const body = { partnerTeam: partner.teamCode, ...selected }
      const result = await mutate(submit ? '/market/trades' : '/market/trades/preview', { body })
      if (result.trade) {
        setSelected(emptySelections())
        setPreview(null)
        return { message: club(result.trade.secondTeam) + '와 트레이드가 성립했습니다.' }
      }
      const review = submit ? result.preview : result
      setPreview(review)
      return { message: review.acceptable ? '현재 조건에서 성립 가능한 거래입니다.' : '거래 조건을 확인하세요.',
        error: !review.acceptable }
    }, message => message)
  }

  return <>
    <p>{options.offseason ? '오프시즌 거래 가능 · 다음 시즌 마감일 ' : '거래 마감일 '}
      {options.tradeDeadline} · {options.open ? '거래 가능' : '거래 기간 종료'}</p>
    <div className="ops-trade-grid">
      <TradeClub team={controlled} side="outgoing" club={club} selected={selected.outgoing} change={change} disabled={busy || !options.open} />
      <TradeClub team={partner} side="incoming" club={club} selected={selected.incoming} change={change} disabled={busy || !options.open} />
    </div>
    <div className="ops-trade-grid">
      {summaries.map(({ teamCode, sentValue, receivedValue, projected }) => (
        <div className="ops-trade-side" key={teamCode}>
          <strong>{club(teamCode)}</strong>
          <p>보내는 가치 {sentValue.toFixed(1)} · 받는 가치 {receivedValue.toFixed(1)}</p>
          <p>예상 연봉 {money(projected.payroll)} · 남은 캡 {money(projected.capRoom)} · 선수 {projected.rosterSize}명 + 예약 {projected.reservedSlots}</p>
        </div>
      ))}
    </div>
    {Boolean(preview?.issues.length) && <ul className="error ops-list">
      {preview.issues.map((issue, index) => <li key={index}>{issue.teamCode && club(issue.teamCode) + ' · '}{issue.message}</li>)}
    </ul>}
    <Feedback feedback={feedback} />
    <div className="actions">
      <button className="secondary" disabled={busy || !options.open} onClick={() => check(false)}>거래 평가</button>
      <button disabled={busy || !options.open} onClick={() => check(true)}>트레이드 제안</button>
    </div>
  </>
}

export function TradePage(props) {
  const { teams, game, club, mutate, busy } = props
  const partners = teams.filter(team => team.code !== game.save.teamCode)
  const [choice, setChoice] = useState('')
  const partner = partners.find(team => team.code === choice) ?? partners[0]
  const trade = useOperationData(props, partner ? '/market/trade-options?partner=' + encodeURIComponent(partner.code) : null)
  return <section className="panel">
    <h2>트레이드 제안 <Help term="트레이드" /></h2>
    <div className="filters"><label>상대 구단
      <select value={partner?.code ?? ''} onChange={event => setChoice(event.target.value)} disabled={busy}>
        {partners.map(team => <option key={team.code} value={team.code}>{club(team.code)}</option>)}
      </select>
    </label></div>
    <ResourceStatus {...trade} />
    {trade.data && <TradeForm key={game.save.id + ':' + partner.code}
      options={trade.data} club={club} mutate={mutate} busy={busy} />}
  </section>
}
