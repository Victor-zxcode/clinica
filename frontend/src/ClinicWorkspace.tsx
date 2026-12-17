import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent, type ReactNode } from 'react'
import type { Role } from './App'
import {
  formatBrazilianPhone,
  formatCep,
  formatCid10,
  formatCpf,
  formatMoneyInput,
  formatPatientSearch,
  formatState,
} from './inputFormatters'
import {
  clinicApi,
  formatCurrency,
  formatDateTime,
  localDateString,
  streamSemanticHistory,
  type ApiPage,
  type Appointment,
  type CashSummary,
  type ClinicalDocument,
  type ClinicalItem,
  type Dashboard,
  type Doctor,
  type Patient,
  type Payout,
  type SemanticHistorySearchResponse,
  type SemanticHistorySource,
  type TimeSlot,
} from './clinicApi'
import './clinic.css'

type User = { name: string; role: Role }
type Page = 'dashboard' | 'agenda' | 'pacientes' | 'prontuario' | 'financeiro'

const pagePaths: Record<Page, string> = {
  dashboard: '/dashboard',
  agenda: '/agenda',
  pacientes: '/pacientes',
  prontuario: '/prontuario',
  financeiro: '/financeiro',
}

const pageTitles: Record<Page, string> = {
  dashboard: 'Visão Geral da Clínica',
  agenda: 'Agenda Inteligente',
  pacientes: 'Cadastro de Pacientes & Privacidade LGPD',
  prontuario: 'Prontuário Eletrônico',
  financeiro: 'Painel Financeiro & Repasse por Médico',
}

const roleLabels: Record<Role, string> = {
  ROLE_ADMIN: 'Administrador',
  ROLE_MEDICO: 'Médico',
  ROLE_RECEPCAO: 'Recepção',
  ROLE_PACIENTE: 'Paciente',
}

const navItems: { page: Page; label: string; icon: string }[] = [
  { page: 'dashboard', label: 'Dashboard', icon: 'dashboard' },
  { page: 'agenda', label: 'Agenda Inteligente', icon: 'calendar' },
  { page: 'prontuario', label: 'Prontuário', icon: 'notes' },
  { page: 'pacientes', label: 'Pacientes & LGPD', icon: 'patients' },
  { page: 'financeiro', label: 'Financeiro', icon: 'payments' },
]

function Icon({ name }: { name: string }) {
  const paths: Record<string, ReactNode> = {
    dashboard: <><rect x="3" y="3" width="8" height="8" rx="1.5" /><rect x="13" y="3" width="8" height="5" rx="1.5" /><rect x="13" y="10" width="8" height="11" rx="1.5" /><rect x="3" y="13" width="8" height="8" rx="1.5" /></>,
    calendar: <><rect x="3" y="5" width="18" height="16" rx="2" /><path d="M16 3v4M8 3v4M3 10h18" /></>,
    notes: <><rect x="5" y="3" width="14" height="18" rx="2" /><path d="M9 8h6m-6 4h6m-6 4h4" /></>,
    patients: <><circle cx="9" cy="8" r="3" /><path d="M3 20v-1a6 6 0 0 1 12 0v1m2-11a3 3 0 0 1 0 6m2 5v-1a6 6 0 0 0-3-5.2" /></>,
    payments: <><rect x="2.5" y="5" width="19" height="14" rx="2" /><path d="M3 10h18m-14 5h4" /></>,
    plus: <path d="M12 5v14m-7-7h14" />,
    arrow: <path d="M5 12h14m-6-6 6 6-6 6" />,
    search: <><circle cx="10.8" cy="10.8" r="6.8" /><path d="m16 16 5 5" /></>,
    clock: <><circle cx="12" cy="12" r="9" /><path d="M12 7v5l3 2" /></>,
    shield: <><path d="M12 3 20 6v5c0 5-3.2 8-8 10-4.8-2-8-5-8-10V6l8-3Z" /><path d="m9 12 2 2 4-4" /></>,
    download: <><path d="M12 3v12m-5-5 5 5 5-5" /><path d="M5 17v4h14v-4" /></>,
    menu: <path d="M4 6h16M4 12h16M4 18h16" />,
    close: <path d="m6 6 12 12M18 6 6 18" />,
    logout: <><path d="M10 17l5-5-5-5m5 5H3" /><path d="M12 3h7a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-7" /></>,
    check: <path d="m5 12 4 4L19 6" />,
  }
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8"
      strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      {paths[name] ?? paths.dashboard}
    </svg>
  )
}

function allowedPages(role: Role): Page[] {
  if (role === 'ROLE_ADMIN') return ['dashboard', 'agenda', 'pacientes', 'financeiro']
  if (role === 'ROLE_MEDICO') return ['dashboard', 'agenda', 'prontuario', 'financeiro']
  if (role === 'ROLE_RECEPCAO') return ['dashboard', 'agenda', 'pacientes', 'financeiro']
  return ['pacientes', 'agenda', 'prontuario']
}

function pageFromPath(path: string): Page {
  return (Object.entries(pagePaths).find(([, value]) => value === path)?.[0] as Page | undefined) ?? 'dashboard'
}

export function ClinicWorkspace({
  user,
  accessToken,
  onLogout,
  logoutMessage,
  isLoggingOut,
}: {
  user: User
  accessToken: string
  onLogout: () => void
  logoutMessage: string
  isLoggingOut: boolean
}) {
  const allowed = useMemo(() => allowedPages(user.role), [user.role])
  const [page, setPage] = useState<Page>(() => pageFromPath(window.location.pathname))
  const [menuOpen, setMenuOpen] = useState(false)

  useEffect(() => {
    function syncPath() {
      const currentPath = window.location.pathname
      const requestedPage = pageFromPath(currentPath)
      const nextPage = allowed.includes(requestedPage) ? requestedPage : allowed[0] ?? 'dashboard'
      setPage(nextPage)
      if (!Object.values(pagePaths).includes(currentPath) || nextPage !== requestedPage) {
        window.history.replaceState(null, '', pagePaths[nextPage])
      }
    }
    window.addEventListener('popstate', syncPath)
    syncPath()
    return () => window.removeEventListener('popstate', syncPath)
  }, [allowed])

  function navigate(nextPage: Page) {
    if (!allowed.includes(nextPage)) return
    window.history.pushState(null, '', pagePaths[nextPage])
    setPage(nextPage)
    setMenuOpen(false)
  }

  return (
    <div className="clinic-shell">
      <aside className={`clinic-sidebar${menuOpen ? ' clinic-sidebar-open' : ''}`}>
        <div>
          <div className="clinic-brand">
            <span className="clinic-brand-mark"><Icon name="shield" /></span>
            <span><strong>Clínica</strong><small>Gestão Clínica LGPD</small></span>
            <button className="clinic-icon-button clinic-mobile-close" aria-label="Fechar menu"
              onClick={() => setMenuOpen(false)}><Icon name="close" /></button>
          </div>
          <nav className="clinic-nav" aria-label="Navegação principal">
            {navItems.filter((item) => allowed.includes(item.page)).map((item) => (
              <button key={item.page} className={`clinic-nav-item${page === item.page ? ' active' : ''}`}
                aria-current={page === item.page ? 'page' : undefined} onClick={() => navigate(item.page)}>
                <Icon name={item.icon} /><span>{user.role === 'ROLE_PACIENTE'
                  ? ({ pacientes: 'Meu Cadastro', agenda: 'Minhas Consultas', prontuario: 'Meu Histórico' } as Partial<Record<Page, string>>)[item.page]
                  : item.label}</span>
              </button>
            ))}
          </nav>
        </div>
        <div className="clinic-sidebar-footer">
          <span className="clinic-avatar">{user.name.slice(0, 1).toUpperCase()}</span>
          <span className="clinic-user-copy"><strong>{user.name}</strong><small>{roleLabels[user.role]}</small></span>
          <button className="clinic-icon-button" aria-label="Sair da conta" title="Sair da conta"
            disabled={isLoggingOut} onClick={onLogout}><Icon name="logout" /></button>
        </div>
      </aside>
      {menuOpen && <button className="clinic-backdrop" aria-label="Fechar menu" onClick={() => setMenuOpen(false)} />}
      <main className="clinic-main">
        <header className="clinic-topbar">
          <button className="clinic-icon-button clinic-menu-button" aria-label="Abrir menu"
            onClick={() => setMenuOpen(true)}><Icon name="menu" /></button>
          <div className="clinic-breadcrumb"><span>Clínica</span><span>/</span><strong>{pageTitles[page]}</strong></div>
          <div className="clinic-topbar-right">
            <span className="clinic-avatar">{user.name.slice(0, 1).toUpperCase()}</span>
          </div>
        </header>
        {logoutMessage && <p className="clinic-notice" role="alert">{logoutMessage}</p>}
        <div className="clinic-content">
          {allowed.length === 0 ? <RestrictedPage onLogout={onLogout} isLoggingOut={isLoggingOut} /> : <>
            {page === 'dashboard' && <DashboardPage role={user.role} navigate={navigate} accessToken={accessToken} />}
            {page === 'agenda' && <AgendaPage role={user.role} accessToken={accessToken} user={user} />}
            {page === 'pacientes' && <PatientPage navigate={navigate} role={user.role} accessToken={accessToken} />}
            {page === 'prontuario' && (user.role === 'ROLE_MEDICO' || user.role === 'ROLE_PACIENTE')
              && <RecordPage role={user.role} accessToken={accessToken} />}
            {page === 'financeiro' && <FinancePage role={user.role} accessToken={accessToken} />}
          </>}
        </div>
      </main>
    </div>
  )
}

function RestrictedPage({ onLogout, isLoggingOut }: { onLogout: () => void; isLoggingOut: boolean }) {
  return <section className="clinic-panel clinic-restricted">
    <span className="clinic-kpi-icon blue"><Icon name="shield" /></span>
    <h1>Portal do paciente</h1>
    <p>A tela para o perfil de paciente não está entre as interfaces documentadas para esta etapa.</p>
    <button className="clinic-secondary-button" onClick={onLogout} disabled={isLoggingOut}>
      <Icon name="logout" /> {isLoggingOut ? 'Encerrando sessão...' : 'Sair da conta'}
    </button>
  </section>
}

function PageHeading({ title, description, action }: { title: string; description?: string; action?: ReactNode }) {
  return <div className="clinic-page-heading"><div><p className="clinic-eyebrow">CLÍNICA</p><h1>{title}</h1>{description && <p className="clinic-subtitle">{description}</p>}</div>{action}</div>
}

function LoadingIndicator({ label }: { label: string }) {
  return <p className="clinic-loading" role="status"><span className="clinic-spinner" aria-hidden="true" />{label}</p>
}

function DashboardPage({
  role,
  navigate,
  accessToken,
}: {
  role: Role
  navigate: (page: Page) => void
  accessToken: string
}) {
  const [data, setData] = useState<Dashboard | null>(null)
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    let active = true
    clinicApi<Dashboard>(`/api/v1/dashboard?data=${localDateString()}`, accessToken)
      .then((result) => { if (active) setData(result) })
      .catch((cause: unknown) => { if (active) setError(cause instanceof Error ? cause.message : 'Falha ao carregar o painel.') })
      .finally(() => { if (active) setLoading(false) })
    return () => { active = false }
  }, [accessToken])

  return <>
    <PageHeading title="Visão Geral da Clínica" description="Acompanhe os indicadores e atendimentos do dia."
      action={<button className="clinic-primary-button" onClick={() => navigate('agenda')}><Icon name="plus" /> Novo Agendamento</button>} />
    {error && <p className="clinic-notice" role="alert">{error}</p>}
    {loading && <LoadingIndicator label="Carregando indicadores..." />}
    <div className="clinic-kpis">
      <Kpi label="Consultas Hoje" value={data?.consultasHoje.toString() ?? '—'} detail="Dados do servidor" icon="calendar" tone="blue" />
      <Kpi label="Taxa de Ocupação" value={data ? `${data.ocupacaoPercentual}%` : '—'} detail="Agenda configurada" icon="dashboard" tone="cyan" />
      <Kpi label="Faturamento Diário" value={data ? formatCurrency(data.faturamentoRecebido) : '—'} detail="Recebimentos do dia" icon="payments" tone="green" />
      {role !== 'ROLE_MEDICO' && <Kpi label="Pendências LGPD" value={data?.pendenciasConsentimento.toString() ?? '—'} detail="Pacientes ativos" icon="shield" tone="amber"
        action={<button className="clinic-text-action" onClick={() => navigate('pacientes')}>Consultar <Icon name="arrow" /></button>} />}
    </div>
    <section className="clinic-panel">
      <div className="clinic-panel-heading"><div><h2>Agendamentos do Dia</h2><p>Lista de pacientes em ordem cronológica com status de confirmação</p></div>
        <button className="clinic-secondary-button" onClick={() => navigate('agenda')}><Icon name="calendar" /> Ver Grade Completa</button>
      </div>
      <div className="clinic-table-wrap"><table className="clinic-table">
        <thead><tr><th>Paciente</th><th>Horário</th><th>Médico Responsável</th><th>Modalidade</th><th>Status</th><th>Atendimento</th></tr></thead>
        <tbody>{data?.proximasConsultas.map((item) => <tr key={item.id}><td><strong>{item.pacienteNome}</strong></td>
          <td className="clinic-mono">{new Intl.DateTimeFormat('pt-BR', { timeStyle: 'short' }).format(new Date(item.inicio))}</td><td>{item.medicoNome}</td><td>{item.modalidade}</td>
          <td><span className={`clinic-status ${item.status.toLowerCase()}`}>{item.status}</span></td>
          <td>{role === 'ROLE_MEDICO' && item.status !== 'CANCELADA'
            ? <button className="clinic-table-action" onClick={() => navigate('prontuario')}>Abrir Prontuário</button>
            : <button className="clinic-table-action" onClick={() => navigate('agenda')}>Detalhes</button>}</td>
        </tr>)}</tbody>
      </table></div>
      {data && data.proximasConsultas.length === 0 && <p className="clinic-empty-message">Não há próximas consultas para hoje.</p>}
    </section>
  </>
}

function Kpi({ label, value, detail, icon, tone, action }: { label: string; value: string; detail: string; icon: string; tone: string; action?: ReactNode }) {
  return <article className="clinic-kpi"><span className={`clinic-kpi-icon ${tone}`}><Icon name={icon} /></span>
    <p>{label}</p><strong>{value}</strong><div className="clinic-kpi-foot"><span>{detail}</span>{action}</div></article>
}

function AgendaPage({ role, accessToken, user }: { role: Role; accessToken: string; user: User }) {
  const [date, setDate] = useState(localDateString())
  const [doctors, setDoctors] = useState<Doctor[]>([])
  const [doctorId, setDoctorId] = useState('')
  const [slots, setSlots] = useState<TimeSlot[]>([])
  const [appointments, setAppointments] = useState<Appointment[]>([])
  const [selectedSlot, setSelectedSlot] = useState<TimeSlot | null>(null)
  const [cancellingAppointment, setCancellingAppointment] = useState<Appointment | null>(null)
  const [cancelJustification, setCancelJustification] = useState('')
  const [isCancelling, setIsCancelling] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [loading, setLoading] = useState(true)

  const loadSchedule = useCallback(async (selectedDate = date, selectedDoctor = doctorId) => {
    try {
      if (role === 'ROLE_PACIENTE') {
        const result = await clinicApi<Appointment[]>(
          `/api/v1/consultas?inicio=${selectedDate}&fim=${selectedDate}`, accessToken)
        setAppointments(result)
        setSlots([])
      } else if (selectedDoctor) {
        const result = await clinicApi<TimeSlot[]>(
          `/api/v1/medicos/${selectedDoctor}/disponibilidade?data=${selectedDate}`, accessToken)
        setSlots(result)
      } else {
        setSlots([])
      }
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Falha ao carregar a agenda.')
    } finally {
      setLoading(false)
    }
  }, [accessToken, date, doctorId, role])

  useEffect(() => {
    if (role === 'ROLE_PACIENTE') return
    clinicApi<Doctor[]>('/api/v1/medicos', accessToken)
      .then((result) => {
        setDoctors(result)
        const ownDoctor = role === 'ROLE_MEDICO'
          ? result.find((doctor) => doctor.nome === user.name)
          : undefined
        const selected = ownDoctor?.id ?? result[0]?.id
        if (selected) setDoctorId((current) => current || String(selected))
        else setLoading(false)
      })
      .catch((cause: unknown) => {
        setError(cause instanceof Error ? cause.message : 'Falha ao carregar médicos.')
        setLoading(false)
      })
  }, [accessToken, role, user.name])

  useEffect(() => {
    if (role === 'ROLE_PACIENTE' || doctorId) void loadSchedule()
  }, [loadSchedule, role, doctorId])

  async function changeStatus(id: number, status: string) {
    try {
      await clinicApi(`/api/v1/consultas/${id}/status`, accessToken, { method: 'PATCH', body: { status } })
      setNotice('Status da consulta atualizado.')
      await loadSchedule()
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Não foi possível atualizar o status.')
    }
  }

  async function cancel() {
    if (!cancellingAppointment || !cancelJustification.trim()) return
    setIsCancelling(true)
    setError('')
    try {
      await clinicApi(`/api/v1/consultas/${cancellingAppointment.id}/cancelamento`, accessToken, {
        method: 'POST',
        body: { justificativa: cancelJustification.trim() },
      })
      setNotice('Consulta cancelada.')
      setCancellingAppointment(null)
      setCancelJustification('')
      await loadSchedule()
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Não foi possível cancelar a consulta.')
    } finally {
      setIsCancelling(false)
    }
  }

  return <>
    <PageHeading title={role === 'ROLE_PACIENTE' ? 'Minhas Consultas' : 'Agenda Inteligente'}
      description={role === 'ROLE_PACIENTE' ? 'Consulte seus agendamentos.' : 'Horários e atendimentos configurados para o período.'} />
    <section className="clinic-panel clinic-filters">
      {role !== 'ROLE_PACIENTE' && role !== 'ROLE_MEDICO' && <label>Médico
        <select value={doctorId} onChange={(event) => { setLoading(true); setError(''); setDoctorId(event.target.value) }}>
          {doctors.map((doctor) => <option value={doctor.id} key={doctor.id}>{doctor.nome} — {doctor.especialidade}</option>)}
        </select></label>}
      <label>Data<input type="date" value={date} onChange={(event) => { setLoading(true); setError(''); setDate(event.target.value) }} /></label>
      {role === 'ROLE_PACIENTE' && <button className="clinic-secondary-button" onClick={() => { setLoading(true); void loadSchedule() }}>Atualizar</button>}
    </section>
    {error && !cancellingAppointment && <p className="clinic-notice" role="alert">{error}</p>}
    {notice && <p className="clinic-notice" role="status">{notice}</p>}
    {loading && <LoadingIndicator label="Carregando agenda..." />}
    {role === 'ROLE_PACIENTE' ? <section className="clinic-panel"><div className="clinic-panel-heading"><div><h2>Agendamentos</h2></div></div>
      <div className="clinic-table-wrap"><table className="clinic-table"><thead><tr><th>Data e hora</th><th>Médico</th><th>Modalidade</th><th>Status</th><th /></tr></thead>
        <tbody>{appointments.map((item) => <tr key={item.id}><td>{formatDateTime(item.inicio)}</td><td>{item.medicoNome}</td><td>{item.modalidade}</td>
          <td><span className={`clinic-status ${item.status.toLowerCase()}`}>{item.status}</span></td>
          <td>{['AGENDADA', 'CONFIRMADA'].includes(item.status) && <button className="clinic-table-action" onClick={() => { setError(''); setCancellingAppointment(item) }}>Cancelar</button>}</td>
        </tr>)}</tbody></table></div>
      {appointments.length === 0 && !loading && <p className="clinic-empty-message">Não há consultas nesta data.</p>}
    </section> : <section className="clinic-panel">
      <div className="clinic-panel-heading"><div><h2>Grade de Horários</h2><p>{doctors.find((doctor) => String(doctor.id) === doctorId)?.nome ?? 'Selecione um médico'}</p></div></div>
      {slots.map((slot) => <div className={`clinic-slot ${slot.disponivel ? 'livre' : 'confirmado'}`} key={slot.inicio}>
        <time>{new Intl.DateTimeFormat('pt-BR', { timeStyle: 'short' }).format(new Date(slot.inicio))}</time>
        <div><strong>{slot.consulta ? `${slot.consulta.pacienteNome} — ${slot.consulta.modalidade}` : 'Horário disponível'}</strong>
          {slot.consulta && <small>{slot.consulta.status}</small>}</div>
        {slot.disponivel && role !== 'ROLE_MEDICO' && <button className="clinic-table-action" onClick={() => setSelectedSlot(slot)}>Agendar</button>}
        {slot.consulta && role !== 'ROLE_MEDICO' && slot.consulta.status === 'AGENDADA'
          && <button className="clinic-table-action" onClick={() => void changeStatus(slot.consulta!.id, 'CONFIRMADA')}>Confirmar</button>}
        {slot.consulta && ['AGENDADA', 'CONFIRMADA'].includes(slot.consulta.status)
          && role !== 'ROLE_MEDICO' && <button className="clinic-table-action" onClick={() => { setError(''); setCancellingAppointment(slot.consulta!) }}>Cancelar</button>}
      </div>)}
      {!loading && slots.length === 0 && <p className="clinic-empty-message">Não há horários configurados para este médico e dia.</p>}
    </section>}
    {selectedSlot && doctorId && <BookingPanel
      accessToken={accessToken}
      doctorId={Number(doctorId)}
      slot={selectedSlot}
      close={() => setSelectedSlot(null)}
      onCreated={() => { setSelectedSlot(null); void loadSchedule(); setNotice('Consulta agendada.') }}
    />}
    {cancellingAppointment && <div className="clinic-modal-backdrop" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget && !isCancelling) setCancellingAppointment(null) }}>
      <form className="clinic-modal" role="dialog" aria-modal="true" aria-labelledby="cancel-appointment-title" onSubmit={(event) => { event.preventDefault(); void cancel() }}>
        <div className="clinic-panel-heading"><div><p className="clinic-eyebrow">AGENDA</p><h2 id="cancel-appointment-title">Cancelar consulta</h2></div>
          <button className="clinic-icon-button" type="button" aria-label="Fechar" disabled={isCancelling} onClick={() => setCancellingAppointment(null)}><Icon name="close" /></button></div>
        <p>{cancellingAppointment.pacienteNome} — {formatDateTime(cancellingAppointment.inicio)}</p>
        <label>Justificativa<textarea required maxLength={1000} rows={3} value={cancelJustification} onChange={(event) => setCancelJustification(event.target.value)} /></label>
        {error && <p className="clinic-notice" role="alert">{error}</p>}
        <div className="clinic-modal-actions"><button className="clinic-secondary-button" type="button" disabled={isCancelling} onClick={() => setCancellingAppointment(null)}>Voltar</button>
          <button className="clinic-danger-button" disabled={isCancelling}>{isCancelling ? 'Cancelando...' : 'Confirmar cancelamento'}</button></div>
        </form>
      </div>}
  </>
}

function BookingPanel({
  accessToken,
  doctorId,
  slot,
  close,
  onCreated,
}: {
  accessToken: string
  doctorId: number
  slot: TimeSlot
  close: () => void
  onCreated: () => void
}) {
  const [patients, setPatients] = useState<Patient[]>([])
  const [patientId, setPatientId] = useState('')
  const [modality, setModality] = useState('PARTICULAR')
  const [notes, setNotes] = useState('')
  const [error, setError] = useState('')
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    clinicApi<ApiPage<Patient>>('/api/v1/pacientes?ativo=true&size=100&sort=nome', accessToken)
      .then((result) => setPatients(result.content.filter((patient) => patient.termoLgpdAceito)))
      .catch((cause: unknown) => setError(cause instanceof Error ? cause.message : 'Falha ao carregar pacientes.'))
  }, [accessToken])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setSaving(true)
    setError('')
    try {
      await clinicApi('/api/v1/consultas', accessToken, {
        method: 'POST',
        body: {
          pacienteId: Number(patientId),
          medicoId: doctorId,
          inicio: slot.inicio,
          modalidade: modality,
          observacoes: notes.trim() || null,
        },
      })
      onCreated()
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Não foi possível agendar a consulta.')
    } finally {
      setSaving(false)
    }
  }

  return <div className="clinic-modal-backdrop" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget) close() }}>
    <form className="clinic-modal" role="dialog" aria-modal="true" aria-labelledby="booking-title" onSubmit={(event) => void submit(event)}>
      <div className="clinic-panel-heading"><div><p className="clinic-eyebrow">NOVO HORÁRIO</p><h2 id="booking-title">Agendar Consulta</h2></div>
        <button className="clinic-icon-button" type="button" aria-label="Fechar" onClick={close}><Icon name="close" /></button></div>
      <p className="clinic-selected-time">{formatDateTime(slot.inicio)}</p>
      <label>Paciente<select required value={patientId} onChange={(event) => setPatientId(event.target.value)}>
        <option value="">Selecione um paciente com consentimento ativo</option>
        {patients.map((patient) => <option value={patient.id} key={patient.id}>{patient.nome}</option>)}
      </select></label>
      <label>Modalidade<select value={modality} onChange={(event) => setModality(event.target.value)}>
        <option value="PARTICULAR">Particular</option><option value="CONVENIO">Convênio</option>
      </select></label>
      <label>Observações<textarea maxLength={2000} rows={3} value={notes} onChange={(event) => setNotes(event.target.value)} /></label>
      {error && <p className="clinic-notice" role="alert">{error}</p>}
      <div className="clinic-modal-actions"><button className="clinic-secondary-button" type="button" onClick={close}>Voltar</button>
        <button className="clinic-primary-button" disabled={saving || !patients.length}>{saving ? 'Salvando...' : 'Confirmar Agendamento'}</button></div>
      {!patients.length && !error && <p className="clinic-empty-message">Cadastre um paciente ativo com consentimento antes de agendar.</p>}
    </form>
  </div>
}

function PatientPage({
  navigate,
  role,
  accessToken,
}: {
  navigate: (page: Page) => void
  role: Role
  accessToken: string
}) {
  const [patients, setPatients] = useState<Patient[]>([])
  const [profile, setProfile] = useState<Patient | null>(null)
  const [editing, setEditing] = useState<Patient | null>(null)
  const [deactivating, setDeactivating] = useState<Patient | null>(null)
  const [consentTarget, setConsentTarget] = useState<Patient | null>(null)
  const [ragPatient, setRagPatient] = useState<Patient | null>(null)
  const [search, setSearch] = useState('')
  const [showForm, setShowForm] = useState(false)
  const [notice, setNotice] = useState('')
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(true)
  const [savingConsent, setSavingConsent] = useState(false)
  const requestSequence = useRef(0)

  const load = useCallback(async (searchTerm: string, requestId: number) => {
    setLoading(true)
    setError('')
    try {
      if (role === 'ROLE_PACIENTE') {
        const patient = await clinicApi<Patient>('/api/v1/pacientes/me', accessToken)
        if (requestSequence.current === requestId) setProfile(patient)
      } else {
        const query = new URLSearchParams({ ativo: 'true', size: '100', sort: 'nome' })
        if (searchTerm.trim()) query.set('q', searchTerm.trim())
        const page = await clinicApi<ApiPage<Patient>>(`/api/v1/pacientes?${query}`, accessToken)
        if (requestSequence.current === requestId) setPatients(page.content)
      }
    } catch (cause) {
      if (requestSequence.current === requestId) {
        setError(cause instanceof Error ? cause.message : 'Falha ao carregar os pacientes.')
      }
    } finally {
      if (requestSequence.current === requestId) setLoading(false)
    }
  }, [accessToken, role])

  useEffect(() => {
    const requestId = ++requestSequence.current
    const timeout = window.setTimeout(() => { void load(search, requestId) }, search.trim() ? 250 : 0)
    return () => window.clearTimeout(timeout)
  }, [load, search])

  async function consent(patientId?: number) {
    setSavingConsent(true)
    setError('')
    try {
      const path = role === 'ROLE_PACIENTE'
        ? '/api/v1/pacientes/me/consentimento'
        : `/api/v1/pacientes/${patientId}/consentimento`
      const updated = await clinicApi<Patient>(path, accessToken, { method: 'POST', body: { aceito: true } })
      if (role === 'ROLE_PACIENTE') setProfile(updated)
      setConsentTarget(null)
      setNotice('Consentimento registrado.')
      const requestId = ++requestSequence.current
      await load(search, requestId)
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Não foi possível registrar o consentimento.')
    } finally {
      setSavingConsent(false)
    }
  }

  async function deactivate(patient: Patient) {
    setError('')
    try {
      await clinicApi<void>(`/api/v1/pacientes/${patient.id}`, accessToken, { method: 'DELETE' })
      setNotice('Cadastro inativado.')
      setDeactivating(null)
      const requestId = ++requestSequence.current
      await load(search, requestId)
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Não foi possível inativar o paciente.')
    }
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const value = (name: string) => String(form.get(name) ?? '').trim()
    const patientBody = {
      nome: value('nome'),
      cpf: value('cpf'),
      dataNascimento: value('dataNascimento'),
      telefone: value('telefone'),
      email: value('email') || null,
      endereco: {
        logradouro: value('logradouro'),
        numero: value('numero'),
        complemento: value('complemento') || null,
        bairro: value('bairro'),
        cidade: value('cidade'),
        estado: value('estado'),
        cep: value('cep'),
      },
      responsavelLegalNome: value('responsavelLegalNome') || null,
      responsavelLegalCpf: value('responsavelLegalCpf') || null,
    }
    setError('')
    try {
      if (editing) {
        await clinicApi(`/api/v1/pacientes/${editing.id}`, accessToken, { method: 'PUT', body: patientBody })
      } else {
        await clinicApi('/api/v1/pacientes', accessToken, {
          method: 'POST',
          body: { ...patientBody, consentimentoAceito: form.get('consentimentoAceito') === 'on' },
        })
      }
      setNotice(editing ? 'Cadastro atualizado.' : 'Paciente cadastrado.')
      setEditing(null)
      setShowForm(false)
      const requestId = ++requestSequence.current
      await load(search, requestId)
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Não foi possível salvar o cadastro.')
    }
  }

  if (role === 'ROLE_PACIENTE') {
    return <>
      <PageHeading title="Meu Cadastro e Consentimento" description="Consulte seus dados e gerencie seu consentimento." />
      {error && !consentTarget && <p className="clinic-notice" role="alert">{error}</p>}
      {loading && <LoadingIndicator label="Carregando seu cadastro..." />}
      {profile && <section className="clinic-panel">
        <h2>{profile.nome}</h2><p>CPF {profile.cpf}</p><p>{profile.email ?? 'E-mail não informado'}</p>
        <p>{profile.telefone}</p><p>{profile.endereco.logradouro}, {profile.endereco.numero} — {profile.endereco.cidade}/{profile.endereco.estado}</p>
        <div className="clinic-consent-state"><Icon name="shield" /><span><strong>{profile.termoLgpdAceito ? 'Consentimento registrado' : 'Consentimento pendente'}</strong>
          {profile.dataAceiteLgpd && <small>{formatDateTime(profile.dataAceiteLgpd)}</small>}</span></div>
        {!profile.termoLgpdAceito && <button className="clinic-primary-button" onClick={() => { setError(''); setConsentTarget(profile) }}>Aceitar termo LGPD</button>}
        <button className="clinic-secondary-button" onClick={() => navigate('agenda')}>Minhas consultas</button>
      </section>}
      {consentTarget && <ConsentConfirmation patient={consentTarget} isPatient onCancel={() => setConsentTarget(null)}
        onConfirm={() => void consent()} error={error} saving={savingConsent} />}
    </>
  }

  return <>
    <PageHeading title="Cadastro de Pacientes & Privacidade LGPD" description="Cadastre e consulte pacientes registrados no banco."
      action={<button className="clinic-primary-button" onClick={() => { setError(''); setEditing(null); setShowForm(true) }}><Icon name="plus" /> Novo Paciente</button>} />
    <section className="clinic-panel clinic-filters clinic-patient-search"><label>Buscar por nome, CPF ou e-mail<input maxLength={150} value={search} onChange={(event) => setSearch(formatPatientSearch(event.target.value))} /></label>
      <button className="clinic-secondary-button clinic-search-button" onClick={() => setSearch((value) => value.trim())}>Buscar</button></section>
    {error && !showForm && !deactivating && !consentTarget && <p className="clinic-notice" role="alert"><strong>Falha na busca:</strong> {error}</p>}
    {notice && <p className="clinic-notice" role="status">{notice}</p>}
    {loading && <LoadingIndicator label={search.trim() ? 'Buscando pacientes...' : 'Carregando pacientes...'} />}
    <section className="clinic-panel"><div className="clinic-panel-heading"><div><h2>Pacientes ativos</h2><p>Resultados provenientes do cadastro da clínica.</p></div></div>
      <div className="clinic-table-wrap"><table className="clinic-table clinic-patient-table"><thead><tr><th>Paciente</th><th>CPF</th><th>Contato</th><th>Consentimento LGPD</th><th>Ações</th></tr></thead>
        <tbody>{patients.map((patient) => <tr key={patient.id}><td><strong>{patient.nome}</strong></td><td>{patient.cpf}</td><td>{patient.telefone}</td>
          <td><span className={`clinic-status ${patient.termoLgpdAceito ? 'confirmado' : 'pendente'}`}>{patient.termoLgpdAceito ? 'Aceito' : 'Pendente'}</span></td>
          <td><div className="clinic-patient-actions"><button className="clinic-table-action" onClick={() => { setError(''); setEditing(patient); setShowForm(true) }}>Editar</button>
            {role === 'ROLE_ADMIN' && <button className="clinic-table-action" onClick={() => setRagPatient(patient)}>Consultar histórico IA</button>}
            {!patient.termoLgpdAceito && <button className="clinic-table-action" onClick={() => { setError(''); setConsentTarget(patient) }}>Registrar aceite</button>}
            <button className="clinic-table-action" onClick={() => setDeactivating(patient)}>Inativar</button></div></td></tr>)}</tbody>
      </table></div>
      {!patients.length && !loading && !error && <div className="clinic-empty-message clinic-search-empty">
        <strong>{search.trim() ? 'Nenhum resultado para esta busca' : 'Ainda não há pacientes ativos'}</strong>
        <span>{search.trim() ? `Não encontramos pacientes para “${search.trim()}”. Confira o nome, CPF ou e-mail e tente novamente.` : 'Cadastre um paciente ou ajuste os filtros para consultar os registros.'}</span>
        {search.trim() && <button className="clinic-text-action" onClick={() => setSearch('')}>Limpar busca</button>}
      </div>}
    </section>
    {ragPatient && <div className="clinic-modal-backdrop" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget) setRagPatient(null) }}>
      <section className="clinic-modal clinic-rag-modal" role="dialog" aria-modal="true" aria-labelledby="rag-modal-title">
        <div className="clinic-panel-heading"><div><p className="clinic-eyebrow">BUSCA SEMÂNTICA</p><h2 id="rag-modal-title">Histórico de {ragPatient.nome}</h2></div>
          <button className="clinic-icon-button" type="button" aria-label="Fechar busca do histórico" onClick={() => setRagPatient(null)}><Icon name="close" /></button></div>
        <SemanticRagPanel key={ragPatient.id} patientId={ragPatient.id} patientName={ragPatient.nome} accessToken={accessToken} />
      </section>
    </div>}
    {showForm && <div className="clinic-modal-backdrop" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget) setShowForm(false) }}>
      <form className="clinic-modal clinic-patient-form" role="dialog" aria-modal="true" aria-labelledby="patient-form-title" onSubmit={(event) => void submit(event)}>
      <section><div className="clinic-panel-heading"><div><h2 id="patient-form-title">{editing ? 'Editar paciente' : 'Novo paciente'}</h2></div>
        <button className="clinic-icon-button" type="button" onClick={() => setShowForm(false)} aria-label="Fechar"><Icon name="close" /></button></div>
        <div className="clinic-form-grid">
          <label>CPF<input name="cpf" type="text" inputMode="numeric" autoComplete="off" maxLength={14} pattern="\d{3}\.\d{3}\.\d{3}-\d{2}" title="Digite os 11 dígitos do CPF." required defaultValue={editing?.cpf ?? ''} onChange={(event) => { event.currentTarget.value = formatCpf(event.currentTarget.value) }} /></label>
          <label className="span-two">Nome completo<input name="nome" required maxLength={150} defaultValue={editing?.nome ?? ''} autoComplete="name" /></label>
          <label>Data de nascimento<input name="dataNascimento" type="date" required defaultValue={editing?.dataNascimento ?? ''} /></label>
          <label>Telefone<input name="telefone" type="tel" inputMode="tel" autoComplete="tel" maxLength={20} pattern="\+?[0-9\s().-]{10,20}" title="Informe telefone com DDD; use +55 para incluir o país." required defaultValue={editing?.telefone ?? ''} onChange={(event) => { event.currentTarget.value = formatBrazilianPhone(event.currentTarget.value) }} /></label>
          <label>E-mail<input name="email" type="email" maxLength={150} autoComplete="email" defaultValue={editing?.email ?? ''} /></label>
        </div></section>
      <section><h2>Endereço</h2><div className="clinic-form-grid">
        <label className="span-two">Logradouro<input name="logradouro" required maxLength={200} autoComplete="address-line1" defaultValue={editing?.endereco.logradouro ?? ''} /></label>
        <label>Número<input name="numero" type="text" inputMode="numeric" pattern="\d{1,20}" title="Informe apenas números." required maxLength={20} autoComplete="address-line2" defaultValue={editing?.endereco.numero ?? ''} onChange={(event) => { event.currentTarget.value = event.currentTarget.value.replace(/\D/g, '').slice(0, 20) }} /></label>
        <label>Complemento<input name="complemento" maxLength={100} defaultValue={editing?.endereco.complemento ?? ''} /></label>
        <label>Bairro<input name="bairro" required maxLength={100} autoComplete="address-level3" defaultValue={editing?.endereco.bairro ?? ''} /></label>
        <label>Cidade<input name="cidade" required maxLength={100} autoComplete="address-level2" defaultValue={editing?.endereco.cidade ?? ''} /></label>
        <label>Estado<input name="estado" required maxLength={2} pattern="[A-Za-z]{2}" title="Informe a sigla de duas letras." defaultValue={editing?.endereco.estado ?? ''} onChange={(event) => { event.currentTarget.value = formatState(event.currentTarget.value) }} /></label>
        <label>CEP<input name="cep" inputMode="numeric" autoComplete="postal-code" required maxLength={9} pattern="\d{5}-?\d{3}" title="Informe os 8 dígitos do CEP." defaultValue={editing?.endereco.cep ?? ''} onChange={(event) => { event.currentTarget.value = formatCep(event.currentTarget.value) }} /></label>
      </div></section>
      <section><h2>Responsável legal (obrigatório para menores)</h2><div className="clinic-form-grid">
        <label>Nome do responsável<input name="responsavelLegalNome" maxLength={150} defaultValue={editing?.responsavelLegalNome ?? ''} /></label>
        <label>CPF do responsável<input name="responsavelLegalCpf" inputMode="numeric" maxLength={14} pattern="(\d{3}\.\d{3}\.\d{3}-\d{2})?" title="Digite os 11 dígitos do CPF." defaultValue={editing?.responsavelLegalCpf ?? ''} onChange={(event) => { event.currentTarget.value = formatCpf(event.currentTarget.value) }} /></label>
      </div></section>
      {!editing && <label className="clinic-checkbox"><input type="checkbox" name="consentimentoAceito" /><span>Confirmo o aceite do termo LGPD pelo paciente.</span></label>}
      {error && <p className="clinic-notice" role="alert">{error}</p>}
      <div className="clinic-form-actions"><button className="clinic-secondary-button" type="button" onClick={() => setShowForm(false)}>Cancelar</button>
        <button className="clinic-primary-button"><Icon name="check" /> Salvar cadastro</button></div>
      </form>
    </div>}
    {deactivating && <div className="clinic-modal-backdrop" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget) setDeactivating(null) }}>
      <section className="clinic-modal clinic-confirm-modal" role="dialog" aria-modal="true" aria-labelledby="deactivate-title">
        <div className="clinic-panel-heading"><div><p className="clinic-eyebrow">CONFIRMAR AÇÃO</p><h2 id="deactivate-title">Inativar paciente?</h2></div>
          <button className="clinic-icon-button" type="button" aria-label="Fechar" onClick={() => setDeactivating(null)}><Icon name="close" /></button></div>
        <p>O cadastro de <strong>{deactivating.nome}</strong> será inativado. O histórico será mantido.</p>
        {error && <p className="clinic-notice" role="alert">{error}</p>}
        <div className="clinic-modal-actions"><button className="clinic-secondary-button" type="button" onClick={() => setDeactivating(null)}>Cancelar</button>
          <button className="clinic-danger-button" type="button" onClick={() => void deactivate(deactivating)}>Inativar cadastro</button></div>
      </section>
    </div>}
    {consentTarget && <ConsentConfirmation patient={consentTarget} onCancel={() => setConsentTarget(null)}
      onConfirm={() => void consent(consentTarget.id)} error={error} saving={savingConsent} />}
  </>
}

function ConsentConfirmation({
  patient,
  isPatient = false,
  onCancel,
  onConfirm,
  error,
  saving,
}: {
  patient: Patient
  isPatient?: boolean
  onCancel: () => void
  onConfirm: () => void
  error: string
  saving: boolean
}) {
  return <div className="clinic-modal-backdrop" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget) onCancel() }}>
    <section className="clinic-modal clinic-confirm-modal" role="dialog" aria-modal="true" aria-labelledby="consent-title">
      <div className="clinic-panel-heading"><div><p className="clinic-eyebrow">CONSENTIMENTO LGPD</p><h2 id="consent-title">Confirmar aceite?</h2></div>
        <button className="clinic-icon-button" type="button" aria-label="Fechar" disabled={saving} onClick={onCancel}><Icon name="close" /></button></div>
      <p>{isPatient ? 'Confirme que você leu e aceita o termo de tratamento de dados da clínica.' : <>Confirme que <strong>{patient.nome}</strong> aceitou o termo de tratamento de dados.</>}</p>
      {error && <p className="clinic-notice" role="alert">{error}</p>}
      <div className="clinic-modal-actions"><button className="clinic-secondary-button" type="button" disabled={saving} onClick={onCancel}>Voltar</button>
        <button className="clinic-primary-button" type="button" disabled={saving} onClick={onConfirm}>{saving ? 'Registrando...' : 'Confirmar aceite'}</button></div>
    </section>
  </div>
}

function RecordPage({ role, accessToken }: { role: Role; accessToken: string }) {
  const [records, setRecords] = useState<ClinicalDocument[]>([])
  const [appointments, setAppointments] = useState<Appointment[]>([])
  const [selectedRecordId, setSelectedRecordId] = useState('')
  const [selectedAppointmentId, setSelectedAppointmentId] = useState('')
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [loading, setLoading] = useState(true)

  const load = useCallback(async () => {
    try {
      const documents = await clinicApi<ClinicalDocument[]>('/api/v1/prontuarios', accessToken)
      setRecords(documents)
      if (documents.length) setSelectedRecordId(String(documents[0].id))
      if (role === 'ROLE_MEDICO') {
        const from = localDateString(new Date(Date.now() - 365 * 24 * 60 * 60 * 1000))
        const to = localDateString()
        const visits = await clinicApi<Appointment[]>(
          `/api/v1/consultas?inicio=${from}&fim=${to}`, accessToken)
        const existingIds = new Set(documents.map((record) => record.consultaId))
        setAppointments(visits.filter((visit) => visit.status === 'CONFIRMADA'
          && new Date(visit.fim) < new Date() && !existingIds.has(visit.id)))
      }
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Falha ao carregar os prontuários.')
    } finally {
      setLoading(false)
    }
  }, [accessToken, role])

  useEffect(() => { void load() }, [load])
  const record = records.find((item) => String(item.id) === selectedRecordId)

  async function createRecord(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    const body = Object.fromEntries(form.entries())
    setError('')
    try {
      const created = await clinicApi<ClinicalDocument>('/api/v1/prontuarios', accessToken, {
        method: 'POST',
        body: { ...body, consultaId: Number(selectedAppointmentId) },
      })
      setRecords((items) => [created, ...items])
      setSelectedRecordId(String(created.id))
      setSelectedAppointmentId('')
      setNotice('Prontuário finalizado e atendimento registrado.')
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Não foi possível registrar o prontuário.')
    }
  }

  async function addItem(kind: 'prescricoes' | 'exames' | 'adendos', event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!record) return
    const formElement = event.currentTarget
    const form = new FormData(formElement)
    const body = Object.fromEntries(form.entries())
    setError('')
    try {
      const item = await clinicApi<ClinicalItem>(`/api/v1/prontuarios/${record.id}/${kind}`, accessToken, { method: 'POST', body })
      setRecords((items) => items.map((current) => current.id !== record.id ? current : {
        ...current,
        prescricoes: kind === 'prescricoes' ? [...current.prescricoes, item] : current.prescricoes,
        exames: kind === 'exames' ? [...current.exames, item] : current.exames,
        adendos: kind === 'adendos' ? [...current.adendos, item] : current.adendos,
      }))
      formElement.reset()
      setNotice('Registro clínico adicionado.')
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Não foi possível salvar o registro clínico.')
    }
  }

  return <>
    <PageHeading title={role === 'ROLE_PACIENTE' ? 'Meu Histórico Clínico' : 'Prontuário Eletrônico'}
      description={role === 'ROLE_PACIENTE' ? 'Consulte seus atendimentos e documentos clínicos.' : 'Acesso exclusivo ao médico responsável pelo atendimento.'} />
    {error && <p className="clinic-notice" role="alert">{error}</p>}
    {notice && <p className="clinic-notice" role="status">{notice}</p>}
    {loading && <LoadingIndicator label="Carregando prontuários..." />}
    {role === 'ROLE_MEDICO' && appointments.length > 0 && <section className="clinic-panel">
      <h2>Atendimentos aguardando prontuário</h2>
      <label>Consulta<select required value={selectedAppointmentId} onChange={(event) => setSelectedAppointmentId(event.target.value)}>
        <option value="">Selecione atendimento realizado</option>
        {appointments.map((item) => <option value={item.id} key={item.id}>{item.pacienteNome} — {formatDateTime(item.inicio)}</option>)}
      </select></label>
      {selectedAppointmentId && <form className="clinic-field-stack" onSubmit={(event) => void createRecord(event)}>
        <label>Queixa principal<textarea name="queixaPrincipal" required maxLength={3000} rows={2} /></label>
        <label>Anamnese<textarea name="anamnese" required maxLength={12000} rows={4} /></label>
        <label>Exame físico<textarea name="exameFisico" maxLength={12000} rows={3} /></label>
        <label>Diagnóstico (CID-10)<input name="diagnosticoCid10" maxLength={8} pattern="[A-Za-z][0-9][A-Za-z0-9](\.[A-Za-z0-9]{1,4})?" title="Use um código CID-10, por exemplo R51 ou A00.0." onChange={(event) => { event.currentTarget.value = formatCid10(event.currentTarget.value) }} /></label>
        <label>Conduta médica<textarea name="condutaMedica" required maxLength={12000} rows={4} /></label>
        <button className="clinic-primary-button">Finalizar e assinar prontuário</button>
      </form>}
    </section>}
    {records.length > 0 && <section className="clinic-panel clinic-record-selector">
      <label>Prontuário<select value={selectedRecordId} onChange={(event) => setSelectedRecordId(event.target.value)}>
        {records.map((item) => <option key={item.id} value={item.id}>{item.pacienteNome} — {formatDateTime(item.criadoEm)}</option>)}
      </select></label>
      {record && <div className={`clinic-record-layout${role === 'ROLE_MEDICO' ? ' clinic-record-with-rag' : ''}`}>
        <div className="clinic-record-main">
          <section className="clinic-panel clinic-record-patient"><div className="clinic-record-patient-heading">
            <div><p className="clinic-eyebrow">PRONTUÁRIO DO PACIENTE</p><h2>{record.pacienteNome}</h2>
              <p>Consulta #{record.consultaId} · {formatDateTime(record.criadoEm)}</p></div>
            <div className="clinic-consent-state"><Icon name="shield" /><span><strong>Prontuário finalizado</strong>
              <small>{record.finalizadoEm && formatDateTime(record.finalizadoEm)}</small></span></div>
          </div><p className="clinic-record-doctor">Atendimento registrado por {record.medicoNome}</p></section>
          <section className="clinic-panel clinic-field-stack"><h2>Registro clínico</h2>
            <p><strong>Queixa:</strong> {record.queixaPrincipal}</p><p><strong>Anamnese:</strong> {record.anamnese}</p>
            {record.exameFisico && <p><strong>Exame físico:</strong> {record.exameFisico}</p>}
            {record.diagnosticoCid10 && <p><strong>CID-10:</strong> {record.diagnosticoCid10}</p>}
            <p><strong>Conduta:</strong> {record.condutaMedica}</p>
          </section>
          {record.prescricoes.length > 0 && <section className="clinic-panel"><h2>Prescrições</h2>{record.prescricoes.map((item) => <p key={item.id}><strong>{item.titulo}</strong> — {item.detalhes}</p>)}</section>}
          {record.exames.length > 0 && <section className="clinic-panel"><h2>Exames solicitados</h2>{record.exames.map((item) => <p key={item.id}><strong>{item.titulo}</strong> — {item.detalhes}</p>)}</section>}
          {record.adendos.length > 0 && <section className="clinic-panel"><h2>Adendos</h2>{record.adendos.map((item) => <p key={item.id}>{formatDateTime(item.criadoEm)} — {item.titulo}</p>)}</section>}
          {role === 'ROLE_MEDICO' && <>
            <form className="clinic-panel clinic-field-stack" onSubmit={(event) => void addItem('prescricoes', event)}><h2>Nova prescrição</h2>
              <label>Medicamento<input name="medicamento" required maxLength={300} /></label>
              <label>Instruções<textarea name="instrucoes" required maxLength={3000} rows={3} /></label>
              <button className="clinic-secondary-button">Emitir prescrição</button></form>
            <form className="clinic-panel clinic-field-stack" onSubmit={(event) => void addItem('exames', event)}><h2>Solicitar exame</h2>
              <label>Exame<input name="exame" required maxLength={300} /></label>
              <label>Indicação<textarea name="indicacao" maxLength={3000} rows={2} /></label>
              <button className="clinic-secondary-button">Solicitar exame</button></form>
            <form className="clinic-panel clinic-field-stack" onSubmit={(event) => void addItem('adendos', event)}><h2>Adicionar adendo</h2>
              <label>Texto<textarea name="texto" required maxLength={12000} rows={3} /></label>
              <button className="clinic-secondary-button">Salvar adendo</button></form>
          </>}
        </div>
        {role === 'ROLE_MEDICO' && <aside className="clinic-record-sidebar">
          <SemanticRagPanel key={record.pacienteId} patientId={record.pacienteId} patientName={record.pacienteNome} accessToken={accessToken} />
        </aside>}
      </div>}
    </section>}
    {!loading && !records.length && <section className="clinic-panel clinic-empty-finance"><Icon name="notes" />
      <h2>Nenhum prontuário registrado</h2><p>Os prontuários aparecerão após o atendimento e o registro pelo médico responsável.</p>
    </section>}
  </>
}

function SemanticRagPanel({ patientId, patientName, accessToken }: { patientId: number; patientName: string; accessToken: string }) {
  const [question, setQuestion] = useState('')
  const [answers, setAnswers] = useState<Array<{
    question: string
    result: SemanticHistorySearchResponse
    complete: boolean
  }>>([])
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(false)
  const streamController = useRef<AbortController | null>(null)
  const quickPrompts = [
    { label: 'Checar alergias', question: 'Quais alergias estão registradas no histórico do paciente?' },
    { label: 'Histórico de hipertensão', question: 'Há histórico de hipertensão arterial nas consultas anteriores?' },
    { label: 'Últimos exames', question: 'Resuma os últimos exames registrados no histórico do paciente.' },
  ]

  useEffect(() => () => streamController.current?.abort(), [])

  async function ask(value: string) {
    const trimmed = value.trim()
    if (!trimmed || loading) return
    const answerIndex = answers.length
    const controller = new AbortController()
    streamController.current = controller
    setError('')
    setLoading(true)
    setAnswers((items) => [...items, {
      question: trimmed,
      result: { resposta: '', fontes: [] },
      complete: false,
    }])
    try {
      await streamSemanticHistory(patientId, trimmed, accessToken, {
        onToken: (fragment) => setAnswers((items) => items.map((answer, index) => index === answerIndex
          ? { ...answer, result: { ...answer.result, resposta: answer.result.resposta + fragment } }
          : answer)),
        onSources: (sources: SemanticHistorySource[]) => setAnswers((items) => items.map((answer, index) => index === answerIndex
          ? { ...answer, result: { ...answer.result, fontes: sources } }
          : answer)),
      }, controller.signal)
      setAnswers((items) => items.map((answer, index) => index === answerIndex
        ? { ...answer, complete: true }
        : answer))
      setQuestion('')
    } catch (cause) {
      if (!controller.signal.aborted) {
        setError(cause instanceof Error ? cause.message : 'Não foi possível consultar o histórico.')
      }
    } finally {
      if (streamController.current === controller) streamController.current = null
      if (!controller.signal.aborted) setLoading(false)
    }
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    void ask(question)
  }

  return <section className="clinic-panel clinic-rag-panel" aria-label={`Assistente clínico para ${patientName}`}>
    <div className="clinic-rag-heading"><div><p className="clinic-eyebrow">ASSISTENTE CLÍNICO</p><h2>Busca no histórico</h2>
      <p className="clinic-rag-description">Consulte registros anteriores de {patientName}; as respostas incluem referências às consultas.</p></div>
      <span className="clinic-rag-scope"><Icon name="shield" />Histórico isolado do paciente</span></div>
    <div className="clinic-rag-prompts" aria-label="Perguntas rápidas">
      {quickPrompts.map((prompt) => <button className="clinic-rag-prompt" type="button" key={prompt.label}
        disabled={loading} onClick={() => void ask(prompt.question)}>{prompt.label}</button>)}
    </div>
    <div className="clinic-rag-messages" aria-live="polite" aria-busy={loading} aria-label="Conversa sobre o histórico do paciente">
      {answers.length === 0 && !loading && <p className="clinic-rag-empty">Faça uma pergunta para consultar os registros anteriores deste paciente.</p>}
      {answers.map((answer, index) => <article className="clinic-rag-exchange" key={`${index}-${answer.question}`}>
        <p className="clinic-rag-question">{answer.question}</p>
        <div className="clinic-rag-answer" aria-label={answer.complete ? 'Resposta concluída' : loading ? 'Resposta em geração' : 'Resposta parcial'}>
          <p>{answer.result.resposta || (loading ? 'Preparando resposta...' : 'A resposta não foi concluída.')}</p>
          <p className="clinic-rag-loading">{answer.complete ? 'Resposta concluída.' : loading ? 'Gerando resposta...' : 'Resposta parcial; a transmissão foi interrompida.'}</p>
          {answer.result.fontes.length > 0 && <div className="clinic-rag-sources">
            {answer.result.fontes.map((source) => <p key={source.consultaId}>Fonte: Consulta nº {source.consultaId} · {new Intl.DateTimeFormat('pt-BR').format(new Date(`${source.dataConsulta}T12:00:00`))} · {source.medicoNome}</p>)}
          </div>}
        </div>
      </article>)}
    </div>
    {loading && <p className="clinic-rag-loading" role="status">Consultando histórico e gerando resposta...</p>}
    {error && <p className="clinic-notice" role="alert">{error}</p>}
    <form className="clinic-rag-input" onSubmit={submit}>
      <input type="text" maxLength={2000} value={question} onChange={(event) => setQuestion(event.target.value)}
        placeholder="Pergunte sobre o histórico..." aria-label="Pergunta sobre o histórico do paciente" required disabled={loading} />
      <button className="clinic-primary-button" type="submit" aria-label="Enviar pergunta" title="Enviar pergunta"
        disabled={loading || !question.trim()}><Icon name="arrow" /></button>
    </form>
  </section>
}

function FinancePage({ role, accessToken }: { role: Role; accessToken: string }) {
  const [date, setDate] = useState(localDateString())
  const [cash, setCash] = useState<CashSummary | null>(null)
  const [payouts, setPayouts] = useState<Payout[]>([])
  const [appointments, setAppointments] = useState<Appointment[]>([])
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [loading, setLoading] = useState(true)

  const load = useCallback(async (selectedDate: string) => {
    try {
      if (role !== 'ROLE_MEDICO') {
        setCash(await clinicApi<CashSummary>(`/api/v1/financeiro/caixa?data=${selectedDate}`, accessToken))
        const result = await clinicApi<Appointment[]>(
          `/api/v1/consultas?inicio=${selectedDate}&fim=${selectedDate}`, accessToken)
        setAppointments(result.filter((item) => item.status !== 'CANCELADA'))
      }
      if (role !== 'ROLE_RECEPCAO') {
        const monthStart = `${selectedDate.slice(0, 7)}-01`
        setPayouts(await clinicApi<Payout[]>(
          `/api/v1/financeiro/repasses?inicio=${monthStart}&fim=${selectedDate}`, accessToken))
      }
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Falha ao carregar o financeiro.')
    } finally {
      setLoading(false)
    }
  }, [accessToken, role])

  useEffect(() => { void load(date) }, [date, load])

  function exportCsv() {
    const lines = role === 'ROLE_MEDICO'
      ? [['Médico', 'Consultas realizadas', 'Valor bruto', 'Percentual repasse', 'Valor repasse'],
        ...payouts.map((item) => [item.medicoNome, item.consultasRealizadas, item.valorBruto, item.percentualRepasse, item.valorRepasse])]
      : [['Forma de pagamento', 'Valor'],
        ['PIX', cash?.pix ?? 0], ['Cartão crédito', cash?.cartaoCredito ?? 0],
        ['Cartão débito', cash?.cartaoDebito ?? 0], ['Dinheiro', cash?.dinheiro ?? 0],
        ['Convênio', cash?.convenio ?? 0], ['Total', cash?.total ?? 0]]
    const csv = lines.map((row) => row.map((field) => `"${String(field).replaceAll('"', '""')}"`).join(';')).join('\r\n')
    const url = URL.createObjectURL(new Blob(['\ufeff', csv], { type: 'text/csv;charset=utf-8' }))
    const link = document.createElement('a')
    link.href = url
    link.download = `financeiro-${date}.csv`
    link.click()
    URL.revokeObjectURL(url)
  }

  return <>
    <PageHeading title={role === 'ROLE_RECEPCAO' ? 'Caixa do Dia' : 'Financeiro & Repasses'}
      description="Valores carregados dos pagamentos e atendimentos registrados."
      action={<button className="clinic-secondary-button" onClick={exportCsv} disabled={!cash && !payouts.length}><Icon name="download" /> Exportar CSV</button>} />
    <section className="clinic-panel clinic-filters"><label>Data<input type="date" value={date} onChange={(event) => { setLoading(true); setError(''); setDate(event.target.value) }} /></label></section>
    {error && <p className="clinic-notice" role="alert">{error}</p>}
    {notice && <p className="clinic-notice" role="status">{notice}</p>}
    {loading && <LoadingIndicator label="Carregando dados financeiros..." />}
    {cash && <section className="clinic-panel"><div className="clinic-panel-heading"><div><h2>Recebimentos do dia</h2><p>{new Intl.DateTimeFormat('pt-BR', { dateStyle: 'long' }).format(new Date(`${cash.data}T12:00:00`))}</p></div></div>
      <div className="clinic-kpis">
        <Kpi label="PIX" value={formatCurrency(cash.pix)} detail="Recebido" icon="payments" tone="blue" />
        <Kpi label="Cartão de crédito" value={formatCurrency(cash.cartaoCredito)} detail="Recebido" icon="payments" tone="cyan" />
        <Kpi label="Cartão de débito" value={formatCurrency(cash.cartaoDebito)} detail="Recebido" icon="payments" tone="green" />
        <Kpi label="Dinheiro" value={formatCurrency(cash.dinheiro)} detail="Recebido" icon="payments" tone="amber" />
        <Kpi label="Convênio" value={formatCurrency(cash.convenio)} detail="Recebido" icon="payments" tone="blue" />
        <Kpi label="Total" value={formatCurrency(cash.total)} detail="Total do caixa" icon="payments" tone="green" />
      </div>
      <h3>Registrar pagamento</h3>
      <div className="clinic-table-wrap"><table className="clinic-table"><thead><tr><th>Consulta</th><th>Valor</th><th>Status</th><th>Pagamento</th></tr></thead>
        <tbody>{appointments.map((item) => <tr key={item.id}><td>{item.pacienteNome} — {formatDateTime(item.inicio)}</td><td>{formatCurrency(item.valorConsulta)}</td><td>{item.status}</td>
          <td><PaymentForm appointment={item} accessToken={accessToken} onSuccess={() => { setNotice('Pagamento registrado.'); void load(date) }} /></td>
        </tr>)}</tbody></table></div>
      {appointments.length === 0 && <p className="clinic-empty-message">Não há consultas para receber na data.</p>}
    </section>}
    {role !== 'ROLE_RECEPCAO' && <section className="clinic-panel">
      <div className="clinic-panel-heading"><div><h2>Repasse por médico</h2><p>Competência até {date}</p></div></div>
      <div className="clinic-table-wrap"><table className="clinic-table"><thead><tr><th>Médico</th><th>Consultas realizadas</th><th>Valor recebido</th><th>Repasse (%)</th><th>Valor do repasse</th></tr></thead>
        <tbody>{payouts.map((item) => <tr key={item.medicoId}><td>{item.medicoNome}</td><td>{item.consultasRealizadas}</td>
          <td>{formatCurrency(item.valorBruto)}</td><td>{item.percentualRepasse}%</td><td>{formatCurrency(item.valorRepasse)}</td></tr>)}</tbody></table></div>
      {!payouts.length && !loading && <p className="clinic-empty-message">Não há repasses registrados neste período.</p>}
    </section>}
  </>
}

function PaymentForm({
  appointment,
  accessToken,
  onSuccess,
}: {
  appointment: Appointment
  accessToken: string
  onSuccess: () => void
}) {
  const [amount, setAmount] = useState(formatMoneyInput(String(appointment.valorConsulta).replace('.', ',')))
  const [method, setMethod] = useState(appointment.modalidade === 'CONVENIO' ? 'CONVENIO' : 'PIX')
  const [saving, setSaving] = useState(false)
  const [open, setOpen] = useState(false)
  const [error, setError] = useState('')

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setSaving(true)
    setError('')
    try {
      await clinicApi('/api/v1/financeiro/pagamentos', accessToken, {
        method: 'POST',
        body: { consultaId: appointment.id, formaPagamento: method, valor: Number(amount.replace(',', '.')) },
      })
      setOpen(false)
      onSuccess()
    } catch (cause) {
      const message = cause instanceof Error ? cause.message : 'Não foi possível registrar o pagamento.'
      setError(message)
    } finally {
      setSaving(false)
    }
  }

  return <>
    <button className="clinic-table-action" type="button" onClick={() => { setError(''); setOpen(true) }}>Registrar pagamento</button>
    {open && <div className="clinic-modal-backdrop" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget && !saving) setOpen(false) }}>
      <form className="clinic-modal" role="dialog" aria-modal="true" aria-labelledby={`payment-title-${appointment.id}`} onSubmit={(event) => void submit(event)}>
        <div className="clinic-panel-heading"><div><p className="clinic-eyebrow">FINANCEIRO</p><h2 id={`payment-title-${appointment.id}`}>Registrar pagamento</h2></div>
          <button className="clinic-icon-button" type="button" aria-label="Fechar" disabled={saving} onClick={() => setOpen(false)}><Icon name="close" /></button></div>
        <p>{appointment.pacienteNome} — {formatDateTime(appointment.inicio)}</p>
        <label>Valor recebido<input aria-label="Valor recebido" type="text" inputMode="decimal" maxLength={11} pattern="\d+(?:,\d{1,2})?" title="Informe um valor positivo com até duas casas decimais." required value={amount} onChange={(event) => setAmount(formatMoneyInput(event.target.value))} /></label>
        <label>Forma de pagamento<select aria-label="Forma de pagamento" value={method} onChange={(event) => setMethod(event.target.value)}>
          {appointment.modalidade === 'CONVENIO' ? <option value="CONVENIO">Convênio</option> : <>
            <option value="PIX">PIX</option><option value="CARTAO_CREDITO">Cartão crédito</option>
            <option value="CARTAO_DEBITO">Cartão débito</option><option value="DINHEIRO">Dinheiro</option></>}
        </select></label>
        {error && <p className="clinic-notice" role="alert">{error}</p>}
        <div className="clinic-modal-actions"><button className="clinic-secondary-button" type="button" disabled={saving} onClick={() => setOpen(false)}>Cancelar</button>
          <button className="clinic-primary-button" disabled={saving}>{saving ? 'Salvando...' : 'Confirmar pagamento'}</button></div>
      </form>
    </div>}
  </>
}
