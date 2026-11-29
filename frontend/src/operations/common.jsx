import { Fragment, useEffect, useRef, useState } from 'react'
import { playerName, matchesPlayerName } from '../names/playerNames.js'

const dollars = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', maximumFractionDigits: 0 })
export const money = value => dollars.format(value)
export const positions = ['PG', 'SG', 'SF', 'PF', 'C', 'G', 'F', 'GF', 'FG', 'FC', 'CF']

export function useOperationData({ api, game, revision }, path, refresh = true) {
  const saveId = game?.save?.id
  const revisionKey = refresh ? revision : null
  const latestApi = useRef(api)
  latestApi.current = api
  const [snapshot, setSnapshot] = useState({})

  useEffect(() => {
    if (!path || !saveId) return
    let live = true
    latestApi.current(path).then(
      data => { if (live) setSnapshot({ data, error: '', saveId, path, revisionKey }) },
      error => { if (live) setSnapshot({ data: null, error: error.message, saveId, path, revisionKey }) }
    )
    return () => { live = false }
  }, [path, revisionKey, saveId])

  if (snapshot.saveId !== saveId || snapshot.path !== path) return { loading: Boolean(path) }
  return { ...snapshot, loading: snapshot.revisionKey !== revisionKey }
}

export function useFeedback() {
  const [feedback, setFeedback] = useState(null)
  const lock = useRef(false)

  async function act(action, describe) {
    if (lock.current) return
    lock.current = true
    setFeedback(null)
    try {
      const result = await action()
      if (describe) {
        const message = describe(result)
        setFeedback(typeof message === 'string' ? { message } : message)
      }
      return result
    } catch (error) {
      setFeedback({ message: error.message, error: true })
    } finally {
      lock.current = false
    }
  }

  return { feedback, setFeedback, act }
}

export function Feedback({ feedback }) {
  return feedback?.message ? (
    <p role={feedback.error ? 'alert' : 'status'} className={feedback.error ? 'error' : 'notice'}>
      {feedback.message}
    </p>
  ) : null
}

export function ResourceStatus({ data, error, loading }) {
  if (error) return <p className="error" role="alert">{error}</p>
  if (loading && !data) return <p className="muted" role="status">게임 정보를 불러오는 중입니다.</p>
  return null
}

export function DataTable({ headers, items, empty = '표시할 항목이 없습니다.', label = '데이터' }) {
  return (
    <div className="table-wrap">
      <table aria-label={label}>
        <thead><tr>{headers.map(header => <th key={header} scope="col">{header}</th>)}</tr></thead>
        <tbody>
          {items.map(({ id, cells, className }) => (
            <tr key={id} className={className}>
              {cells.map((cell, index) => <td key={index}>{cell ?? '—'}</td>)}
            </tr>
          ))}
          {items.length === 0 && <tr><td className="muted" colSpan={headers.length}>{empty}</td></tr>}
        </tbody>
      </table>
    </div>
  )
}

export function PositionSelect({ value, onChange }) {
  return (
    <label>
      포지션
      <select value={value} onChange={event => onChange(event.target.value)}>
        <option value="">전체</option>
        {positions.map(position => <option key={position}>{position}</option>)}
      </select>
    </label>
  )
}

export function Rating({ value }) {
  const tier = value >= 75 ? 'strong' : value >= 60 ? 'steady' : 'developing'
  return <span className={'rating ops-rating ops-rating-' + tier}>{value}</span>
}

const ratingLabels = {
  inside: '골밑슛', midrange: '미드레인지', threePoint: '3점슛', freeThrow: '자유투',
  passing: '패스', dribbling: '드리블', defense: '수비', rebounding: '리바운드',
  speed: '속도', offensiveIq: '공격 지능', defensiveIq: '수비 지능'
}

export function RatingDetails({ ratings, previous }) {
  return (
    <details className="ops-rating-details">
      <summary aria-label="더보기 · 세부 능력치">더보기</summary>
      <dl>{Object.entries(ratingLabels).map(([key, label]) => (
        <Fragment key={key}><dt>{label}</dt><dd>{previous ? previous[key] + ' → ' : ''}{ratings[key]}</dd></Fragment>
      ))}</dl>
    </details>
  )
}

export const activityLabels = {
  TRADE: '내 구단 트레이드', AUTO: '컴퓨터 트레이드', RELEASE: '방출',
  SIGNING: 'FA 영입', RENEWAL: '재계약', REPLACEMENT: '가상 대체 선수 생성'
}

export function TransactionHistory(props) {
  const trades = useOperationData(props, '/market/trades')
  const contracts = useOperationData(props, '/market/contracts')
  const [filter, setFilter] = useState('ALL')
  const [search, setSearch] = useState('')
  const { club } = props
  const entries = [
    ...(trades.data ?? []).map(trade => ({
      id: 'trade-' + trade.id,
      date: trade.gameDate,
      type: trade.automatic ? 'AUTO' : 'TRADE',
      team: [trade.firstTeam, trade.secondTeam].map(club).join(' ↔ '),
      players: trade.assets.filter(asset => asset.assetKind === 'PLAYER').map(asset => asset.playerName),
      details: trade.assets.map(asset => (asset.assetKind === 'PLAYER'
        ? playerName(asset.playerName)
        : asset.draftYear + '년 ' + asset.draftRound + 'R (' + club(asset.originalTeam) + ')') + ' → ' + club(asset.toTeam)).join(' · ')
    })),
    ...(contracts.data ?? []).map(entry => ({
      id: 'contract-' + entry.id,
      date: entry.gameDate,
      type: entry.replacement ? 'REPLACEMENT' : entry.kind,
      team: club(entry.teamCode),
      players: [entry.playerName],
      details: playerName(entry.playerName) + ' · ' + money(entry.annualSalary) + '/년 · ' + entry.contractEndYear + '년 만료'
    }))
  ].filter(entry => (filter === 'ALL' || entry.type === filter)
    && (!search.trim() || entry.players.some(player => matchesPlayerName(player, search))))
    .sort((a, b) => b.date.localeCompare(a.date))

  return (
    <section className="panel">
      <h2>거래 기록</h2>
      <div className="filters">
        <label>선수 검색<input type="search" value={search} onChange={event => setSearch(event.target.value)}
          placeholder="영어 또는 한국어 이름" /></label>
        <label>유형
          <select value={filter} onChange={event => setFilter(event.target.value)}>
            <option value="ALL">전체</option>
            {Object.entries(activityLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
      </div>
      <ResourceStatus {...trades} />
      <ResourceStatus {...contracts} />
      {(trades.data || contracts.data) && <DataTable label="거래 기록" headers={['날짜', '유형', '구단', '내용']}
        items={entries.map(entry => ({ id: entry.id, cells: [entry.date, activityLabels[entry.type], entry.team, entry.details] }))} />}
    </section>
  )
}
