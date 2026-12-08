window.__ModuleLoader__.load({
  id: 'dsh-florapin-android-emulator',
  factory: (require) => {
    const module = { exports: {} }
    const exports = module.exports
    const {
      createElement: h,
      useCallback,
      useEffect,
      useRef,
      useState,
      useSyncExternalStore,
    } = require('react')

    const name = 'florapin-android-emulator-client'
    const inject = ['slots']

const API_ROOT = '/api/florapin-android-emulator'

const colors = {
  // Theme tokens are defined for both DSH light and dark appearances.
  panel: 'var(--dsw-alias-bg-overlay, #101217)',
  raised: 'var(--dsw-alias-bg-layer-1, #191c23)',
  border: 'var(--dsw-alias-border-l2, #343944)',
  text: 'var(--dsw-alias-label-primary, #f4f6fa)',
  muted: 'var(--dsw-alias-label-secondary, #aab1bd)',
  accent: 'var(--dsw-alias-state-success-primary, #72d572)',
  danger: 'var(--dsw-alias-state-error-primary, #ff7676)',
}

function createPanelController() {
  // The panel is deliberately closed on every page load. Opening it is an
  // explicit session action so it never obscures a reloaded conversation.
  let open = false
  const listeners = new Set()
  const emit = () => { for (const listener of listeners) listener() }
  return {
    getSnapshot: () => open,
    subscribe(listener) {
      listeners.add(listener)
      return () => { listeners.delete(listener) }
    },
    toggle() {
      open = !open
      emit()
    },
    close() {
      if (!open) return
      open = false
      emit()
    },
  }
}

async function requestJson(path, options) {
  const response = await fetch(`${API_ROOT}${path}`, options)
  const value = await response.json().catch(() => ({}))
  if (!response.ok || value.ok === false) throw new Error(value.error || `Requête refusée (${response.status}).`)
  return value
}

const buttonStyle = {
  border: `1px solid ${colors.border}`,
  borderRadius: 8,
  padding: '7px 10px',
  background: colors.raised,
  color: colors.text,
  cursor: 'pointer',
  fontSize: 12,
  fontWeight: 650,
}

function ActionButton({ children, disabled, onClick, primary, danger, title }) {
  return h('button', {
    type: 'button',
    disabled,
    title,
    onClick,
    style: {
      ...buttonStyle,
      ...(primary ? { background: '#256a35', borderColor: '#3b9450', color: '#ffffff' } : {}),
      ...(danger ? { color: colors.danger } : {}),
      ...(disabled ? { opacity: 0.5, cursor: 'not-allowed' } : {}),
    },
  }, children)
}

function StatusPill({ connected, booted }) {
  const label = booted ? 'Prêt' : connected ? 'Démarrage…' : 'Hors ligne'
  const tone = booted ? colors.accent : connected ? '#ffc96b' : colors.muted
  return h('span', {
    style: {
      display: 'inline-flex',
      alignItems: 'center',
      gap: 6,
      padding: '4px 8px',
      borderRadius: 999,
      background: colors.raised,
      color: tone,
      fontSize: 11,
      fontWeight: 700,
    },
  }, h('span', {
    style: { width: 7, height: 7, borderRadius: '50%', background: tone },
  }), label)
}

function AndroidHeaderToggle({ panel }) {
  const open = useSyncExternalStore(panel.subscribe, panel.getSnapshot, panel.getSnapshot)
  return h('button', {
    type: 'button',
    onClick: panel.toggle,
    title: open ? 'Masquer l’émulateur Android' : 'Afficher l’émulateur Android',
    'aria-pressed': open,
    style: {
      ...buttonStyle,
      padding: '5px 9px',
      display: 'inline-flex',
      alignItems: 'center',
      gap: 6,
    },
  }, h('span', null, '🤖'), h('span', null, 'Android'))
}

function AndroidPanel({ panel }) {
  const open = useSyncExternalStore(panel.subscribe, panel.getSnapshot, panel.getSnapshot)
  const [status, setStatus] = useState(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState('')
  const [configOpen, setConfigOpen] = useState(false)
  const [config, setConfig] = useState(null)
  const [configDraft, setConfigDraft] = useState(null)
  const [screenUrl, setScreenUrl] = useState('')
  const imageRef = useRef(null)
  const screenUrlRef = useRef('')
  const screenLoadingRef = useRef(false)

  const refreshStatus = useCallback(async () => {
    try {
      const value = await requestJson('/status')
      setStatus(value)
      setError('')
    } catch (nextError) {
      setError(nextError instanceof Error ? nextError.message : String(nextError))
    }
  }, [])

  const refreshConfig = useCallback(async () => {
    try {
      const value = await requestJson('/config')
      setConfig(value)
      setConfigDraft(value.config)
    } catch (nextError) {
      setError(nextError instanceof Error ? nextError.message : String(nextError))
    }
  }, [])

  const saveConfig = useCallback(async () => {
    if (!configDraft) return
    setBusy('config')
    setError('')
    try {
      const value = await requestJson('/config', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify(configDraft),
      })
      setConfig(value)
      setConfigDraft(value.config)
      await refreshStatus()
      setConfigOpen(false)
    } catch (nextError) {
      setError(nextError instanceof Error ? nextError.message : String(nextError))
    } finally {
      setBusy('')
    }
  }, [configDraft, refreshStatus])

  const refreshScreen = useCallback(async () => {
    if (screenLoadingRef.current) return
    screenLoadingRef.current = true
    try {
      const response = await fetch(`${API_ROOT}/screenshot?v=${Date.now()}`, { cache: 'no-store' })
      if (!response.ok) throw new Error(`Capture indisponible (${response.status}).`)
      const nextUrl = window.URL.createObjectURL(await response.blob())
      const previousUrl = screenUrlRef.current
      screenUrlRef.current = nextUrl
      setScreenUrl(nextUrl)
      if (previousUrl) window.URL.revokeObjectURL(previousUrl)
    } catch (nextError) {
      setError(nextError instanceof Error ? nextError.message : String(nextError))
    } finally {
      screenLoadingRef.current = false
    }
  }, [])

  useEffect(() => () => {
    if (screenUrlRef.current) window.URL.revokeObjectURL(screenUrlRef.current)
  }, [])

  useEffect(() => {
    if (!open) return undefined
    void refreshStatus()
    const id = window.setInterval(() => { void refreshStatus() }, 2200)
    return () => { window.clearInterval(id) }
  }, [open, refreshStatus])

  const ready = status?.emulator?.booted === true
  useEffect(() => {
    if (!open || !ready) return undefined
    void refreshScreen()
    const id = window.setInterval(() => { void refreshScreen() }, 1200)
    return () => { window.clearInterval(id) }
  }, [open, ready, refreshScreen])

  const runAction = useCallback(async (action) => {
    setBusy(action)
    setError('')
    try {
      await requestJson('/action', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ action }),
      })
      await refreshStatus()
    } catch (nextError) {
      setError(nextError instanceof Error ? nextError.message : String(nextError))
    } finally {
      setBusy('')
    }
  }, [refreshStatus])

  const sendInput = useCallback(async (input) => {
    try {
      await requestJson('/input', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify(input),
      })
      window.setTimeout(() => { void refreshScreen() }, 180)
    } catch (nextError) {
      setError(nextError instanceof Error ? nextError.message : String(nextError))
    }
  }, [refreshScreen])

  const tapScreen = useCallback((event) => {
    const image = imageRef.current
    if (!image || !image.naturalWidth || !image.naturalHeight) return
    const rect = image.getBoundingClientRect()
    const scale = Math.min(rect.width / image.naturalWidth, rect.height / image.naturalHeight)
    const renderedWidth = image.naturalWidth * scale
    const renderedHeight = image.naturalHeight * scale
    const left = rect.left + (rect.width - renderedWidth) / 2
    const top = rect.top + (rect.height - renderedHeight) / 2
    const localX = event.clientX - left
    const localY = event.clientY - top
    if (localX < 0 || localY < 0 || localX > renderedWidth || localY > renderedHeight) return
    const x = Math.round(localX / scale)
    const y = Math.round(localY / scale)
    void sendInput({ action: 'tap', x, y })
  }, [sendInput])

  if (!open) {
    return h('button', {
      type: 'button',
      onClick: panel.toggle,
      title: 'Afficher l’émulateur Android',
      'aria-label': 'Afficher l’émulateur Android',
      style: {
        ...buttonStyle,
        position: 'absolute',
        right: 0,
        top: '45%',
        padding: '10px 8px',
        borderRadius: '10px 0 0 10px',
        boxShadow: '0 8px 28px rgba(0,0,0,.35)',
        pointerEvents: 'auto',
      },
    }, '🤖')
  }

  const emulator = status?.emulator || {}
  const operation = status?.operation || {}
  const operationRunning = operation.status === 'running'
  const controlsDisabled = Boolean(busy) || operationRunning
  const operationTone = operation.status === 'error'
    ? colors.danger
    : operation.status === 'success' ? colors.accent : colors.muted

  return h('aside', {
    'aria-label': 'Émulateur Android FloraPin',
    style: {
      position: 'absolute',
      top: 10,
      right: 10,
      bottom: 10,
      width: 'min(430px, calc(100vw - 28px))',
      display: 'flex',
      flexDirection: 'column',
      overflow: 'hidden',
      border: `1px solid ${colors.border}`,
      borderRadius: 14,
      background: colors.panel,
      color: colors.text,
      boxShadow: '0 18px 60px rgba(0,0,0,.48)',
      pointerEvents: 'auto',
    },
  },
  h('header', {
    style: {
      display: 'flex',
      alignItems: 'center',
      justifyContent: 'space-between',
      gap: 12,
      padding: '11px 12px',
      borderBottom: `1px solid ${colors.border}`,
    },
  },
  h('div', { style: { display: 'flex', alignItems: 'center', gap: 9 } },
    h('strong', { style: { fontSize: 13 } }, '🤖 FloraPin Android'),
    h(StatusPill, { connected: emulator.connected === true, booted: emulator.booted === true }),
  ),
  h('button', {
    type: 'button',
    onClick: panel.close,
    title: 'Fermer le panneau',
    style: { ...buttonStyle, padding: '4px 8px', fontSize: 16 },
  }, '×')),

  h('div', {
    style: {
      flex: 1,
      minHeight: 0,
      overflow: 'auto',
      padding: 12,
      display: 'flex',
      flexDirection: 'column',
      gap: 10,
    },
  },
  h('div', {
    style: {
      display: 'grid',
      gridTemplateColumns: 'repeat(2, minmax(0, 1fr))',
      gap: 7,
    },
  },
  h(ActionButton, {
    disabled: controlsDisabled || emulator.connected === true,
    primary: true,
    onClick: () => { void runAction('start-emulator') },
  }, busy === 'start-emulator' ? 'Démarrage…' : 'Démarrer AVD'),
  h(ActionButton, {
    disabled: controlsDisabled,
    onClick: () => { void runAction('build') },
  }, busy === 'build' ? 'Build…' : 'Build debug'),
  h(ActionButton, {
    disabled: controlsDisabled || !ready,
    primary: true,
    onClick: () => { void runAction('install-launch') },
  }, busy === 'install-launch' ? 'Installation…' : 'Installer + lancer'),
  h(ActionButton, {
    disabled: controlsDisabled || !ready,
    onClick: () => { void runAction('launch') },
  }, 'Relancer l’app')),

  h('div', { style: { display: 'flex', gap: 7 } },
    h(ActionButton, { disabled: !ready, onClick: () => { void sendInput({ action: 'back' }) } }, '← Retour'),
    h(ActionButton, { disabled: !ready, onClick: () => { void sendInput({ action: 'home' }) } }, '⌂ Accueil'),
    h(ActionButton, { disabled: !ready, onClick: () => { void refreshScreen() } }, '↻ Capture'),
    h(ActionButton, {
      disabled: controlsDisabled || !emulator.connected,
      danger: true,
      onClick: () => { void runAction('stop-emulator') },
    }, 'Arrêter')),

   h(ActionButton, {
     disabled: busy === 'config',
     onClick: () => {
       const nextOpen = !configOpen
       setConfigOpen(nextOpen)
       if (nextOpen) void refreshConfig()
     },
   }, configOpen ? 'Masquer la configuration' : '⚙ Configurer le plugin'),

   configOpen ? h('section', {
     style: { padding: 10, borderRadius: 9, border: `1px solid ${colors.border}`, background: colors.raised },
   }, !configDraft
     ? h('div', { style: { color: colors.muted, fontSize: 12 } }, 'Chargement des réglages…')
     : h('form', {
       onSubmit: event => { event.preventDefault(); void saveConfig() },
       style: { display: 'flex', flexDirection: 'column', gap: 8 },
     },
     h('strong', { style: { fontSize: 12 } }, 'Configuration persistante'),
     h('div', { style: { color: colors.muted, fontSize: 10.5 } }, 'Les nouveaux chemins sont enregistrés dans les réglages du Harness et appliqués immédiatement.'),
     ...[
       ['workspace', 'Projet FloraPin'], ['androidSdk', 'Android SDK'], ['avdHome', 'Dossier des AVD'],
       ['avdName', 'Nom de l’AVD'], ['applicationId', 'Identifiant de l’application'], ['activity', 'Activité de lancement'],
     ].map(([field, label]) => h('label', {
       key: field,
       style: { display: 'flex', flexDirection: 'column', gap: 3, fontSize: 10.5, color: colors.muted },
     }, label, h('input', {
       value: configDraft[field] || '', required: true,
       onChange: event => { setConfigDraft({ ...configDraft, [field]: event.target.value }) },
       style: { boxSizing: 'border-box', width: '100%', border: `1px solid ${colors.border}`, borderRadius: 6, padding: '6px 7px', background: colors.panel, color: colors.text, fontSize: 11 },
     }))),
     h('div', { style: { display: 'flex', justifyContent: 'flex-end', gap: 7, marginTop: 2 } },
       h(ActionButton, { disabled: busy === 'config', onClick: () => { setConfigOpen(false) } }, 'Annuler'),
       h(ActionButton, { disabled: busy === 'config' || config?.writable === false, primary: true, onClick: () => { void saveConfig() } }, busy === 'config' ? 'Enregistrement…' : 'Enregistrer'),
     ),
   )) : null,

  h('div', {
    style: {
      position: 'relative',
      display: 'flex',
      justifyContent: 'center',
      alignItems: 'center',
      height: 'min(62vh, 650px)',
      minHeight: 260,
      flexShrink: 0,
      overflow: 'hidden',
      borderRadius: 12,
      border: `1px solid ${colors.border}`,
      background: '#050608',
    },
  }, ready && screenUrl
    ? h('img', {
      ref: imageRef,
      src: screenUrl,
      alt: 'Écran actuel de l’émulateur Android',
      title: 'Cliquer pour toucher l’écran Android',
      onClick: tapScreen,
      draggable: false,
      style: {
        display: 'block',
        width: '100%',
        height: '100%',
        objectFit: 'contain',
        cursor: 'crosshair',
        userSelect: 'none',
      },
    })
    : h('div', { style: { padding: 28, textAlign: 'center', color: colors.muted, fontSize: 12 } },
      ready ? 'Chargement de la capture…' : emulator.connected ? 'Android démarre. La capture apparaîtra dès que le système sera prêt.' : 'Démarrez l’AVD pour afficher et piloter FloraPin ici.',
    )),

  h('section', {
    style: {
      padding: '9px 10px',
      borderRadius: 9,
      border: `1px solid ${colors.border}`,
      background: colors.raised,
      fontSize: 11,
      lineHeight: 1.45,
    },
  },
  h('div', { style: { display: 'flex', justifyContent: 'space-between', gap: 8 } },
    h('strong', null, operation.label || 'Opération'),
    h('span', { style: { color: operationTone } }, operation.status || 'idle'),
  ),
  h('div', { style: { marginTop: 4, color: colors.muted } }, operation.message || 'Prêt.'),
  operation.output ? h('details', { style: { marginTop: 6 } },
    h('summary', { style: { cursor: 'pointer' } }, 'Sortie technique'),
    h('pre', {
      style: {
        margin: '6px 0 0',
        maxHeight: 140,
        overflow: 'auto',
        whiteSpace: 'pre-wrap',
        wordBreak: 'break-word',
        fontSize: 10,
      },
    }, operation.output),
  ) : null),

  error ? h('div', {
    role: 'alert',
    style: {
      padding: '8px 10px',
      borderRadius: 8,
      background: 'rgba(160,35,35,.18)',
      color: colors.danger,
      fontSize: 11,
    },
  }, error) : null,

  h('p', { style: { margin: 0, color: colors.muted, fontSize: 10.5, lineHeight: 1.45 } },
    'Cliquez sur la capture pour toucher l’écran. Pour joindre l’image à la conversation, demandez à l’agent une capture : l’outil android_emulator_screenshot est disponible.',
  )))
}

function apply(ctx) {
  const panel = createPanelController()
  ctx.slots.inject('shell.overlay', () => ctx.slots.register({
    name: 'shell.overlay',
    id: 'florapin-android-emulator-panel',
    order: 35,
    label: 'Émulateur Android',
    inject: () => ({ panel }),
  }, AndroidPanel))
  ctx.slots.inject('conversation.session.header.utilities', () => ctx.slots.register({
    name: 'conversation.session.header.utilities',
    id: 'florapin-android-emulator-toggle',
    order: 35,
    label: 'Android',
    inject: () => ({ panel }),
  }, AndroidHeaderToggle))
}

    exports.name = name
    exports.inject = inject
    exports.apply = apply
    return module.exports
  },
})
