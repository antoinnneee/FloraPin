import { Buffer } from 'node:buffer'
import { join } from 'node:path'
import { defineTool } from '@deepseek-ai/dsh-tools'
import Schema from '@deepseek-ai/schemastery'

export const name = 'florapin-android-emulator'
export const inject = ['webServer', 'subprocess', 'tools', 'settings']

const API_ROOT = '/api/florapin-android-emulator'
const SETTINGS_NAMESPACE = 'florapin-android-emulator'
const SETTING_FIELDS = ['workspace', 'androidSdk', 'avdHome', 'avdName', 'applicationId', 'activity']
const MAX_CAPTURE_BYTES = 24 * 1024 * 1024
const MAX_OUTPUT_BYTES = 256 * 1024

function json(res, status, value) {
  const body = JSON.stringify(value)
  res.statusCode = status
  res.setHeader('content-type', 'application/json; charset=utf-8')
  res.setHeader('cache-control', 'no-store')
  res.end(body)
}

function methodNotAllowed(res, methods) {
  res.setHeader('allow', methods.join(', '))
  json(res, 405, { ok: false, error: 'Méthode non autorisée.' })
}

function errorMessage(error) {
  return error instanceof Error ? error.message : String(error)
}

async function readJson(req, maxBytes = 4096) {
  const chunks = []
  let bytes = 0
  for await (const chunk of req) {
    const value = Buffer.from(chunk)
    bytes += value.length
    if (bytes > maxBytes) throw new Error('Requête trop volumineuse.')
    chunks.push(value)
  }
  if (chunks.length === 0) return {}
  return JSON.parse(Buffer.concat(chunks).toString('utf8'))
}

function publicOperation(operation) {
  return {
    id: operation.id,
    kind: operation.kind,
    label: operation.label,
    status: operation.status,
    message: operation.message,
    output: operation.output.slice(-12000),
    startedAt: operation.startedAt,
    finishedAt: operation.finishedAt,
  }
}

export function apply(ctx, config = {}) {
  const baseSettings = {
    workspace: String(config.workspace || '').trim(),
    androidSdk: String(config.androidSdk || '').trim(),
    avdHome: String(config.avdHome || '').trim(),
    avdName: String(config.avdName || 'Medium_Phone_API_36.1').trim(),
    applicationId: String(config.applicationId || 'com.florapin.app.debug').trim(),
    activity: String(config.activity || 'com.florapin.app.MainActivity').trim(),
  }
  if (SETTING_FIELDS.some(field => !baseSettings[field])) {
    throw new Error('FloraPin Android emulator config requires workspace, androidSdk, avdHome, avdName, applicationId and activity.')
  }
  const settingsScope = ctx.settings.register(SETTINGS_NAMESPACE, Schema.object({
    workspace: Schema.string().min(1),
    androidSdk: Schema.string().min(1),
    avdHome: Schema.string().min(1),
    avdName: Schema.string().min(1),
    applicationId: Schema.string().min(1),
    activity: Schema.string().min(1),
  }), { base: baseSettings, applies: 'live' })

  let workspace = baseSettings.workspace
  let androidSdk = baseSettings.androidSdk
  let avdHome = baseSettings.avdHome
  let avdName = baseSettings.avdName
  let applicationId = baseSettings.applicationId
  let activity = baseSettings.activity
  let adb = ''
  let emulator = ''
  let component = ''
  let emulatorEnv = {}
  const cmd = process.env.ComSpec || 'C:\\Windows\\System32\\cmd.exe'
  function applySettings(next) {
    workspace = String(next.workspace).trim()
    androidSdk = String(next.androidSdk).trim()
    avdHome = String(next.avdHome).trim()
    avdName = String(next.avdName).trim()
    applicationId = String(next.applicationId).trim()
    activity = String(next.activity).trim()
    adb = join(androidSdk, 'platform-tools', 'adb.exe')
    emulator = join(androidSdk, 'emulator', 'emulator.exe')
    component = `${applicationId}/${activity}`
    emulatorEnv = { ANDROID_AVD_HOME: avdHome }
  }
  function publicSettings() {
    return { workspace, androidSdk, avdHome, avdName, applicationId, activity }
  }
  applySettings(settingsScope.get())
  ctx.on('settings/updated', (namespace, next) => {
    if (String(namespace) === SETTINGS_NAMESPACE) applySettings(next)
  })

  let operation = {
    id: 0,
    kind: 'idle',
    label: 'Prêt',
    status: 'idle',
    message: 'Aucune opération en cours.',
    output: '',
    startedAt: null,
    finishedAt: null,
  }
  let operationHandle
  let emulatorHandle
  let capturePromise
  let cachedStatus
  let cachedStatusAt = 0

  async function collectBinary(argv, options = {}) {
    const handle = ctx.subprocess.spawn({
      argv,
      cwd: options.cwd || workspace,
      env: options.env,
      signal: options.signal,
      graceMs: 3000,
      stdio: {
        stdin: 'ignore',
        stdout: 'pipe',
        stderr: { maxBytes: 64 * 1024 },
      },
    })
    const chunks = []
    let size = 0
    const stdout = (async () => {
      if (!handle.stdout) return
      for await (const chunk of handle.stdout) {
        const bytes = Buffer.from(chunk)
        size += bytes.length
        if (size > (options.maxBytes || MAX_CAPTURE_BYTES)) {
          handle.terminate()
          throw new Error('La capture dépasse la taille maximale autorisée.')
        }
        chunks.push(bytes)
      }
    })()
    const [outcomeResult, stdoutResult] = await Promise.allSettled([handle.done, stdout])
    if (stdoutResult.status === 'rejected') throw stdoutResult.reason
    if (outcomeResult.status === 'rejected') throw outcomeResult.reason
    const outcome = outcomeResult.value
    const stderr = handle.collected.stderr?.readFrom(0).text.trim() || ''
    if (outcome.exitCode !== 0) {
      throw new Error(stderr || `La commande a échoué avec le code ${String(outcome.exitCode)}.`)
    }
    return Buffer.concat(chunks)
  }

  async function collectText(argv, options = {}) {
    const handle = ctx.subprocess.spawn({
      argv,
      cwd: options.cwd || workspace,
      env: options.env,
      graceMs: 5000,
      stdio: {
        stdin: 'ignore',
        stdout: { maxBytes: MAX_OUTPUT_BYTES },
        stderr: { maxBytes: MAX_OUTPUT_BYTES },
      },
    })
    if (options.trackOperation) operationHandle = handle
    try {
      const outcome = await handle.done
      const stdout = handle.collected.stdout?.readFrom(0).text || ''
      const stderr = handle.collected.stderr?.readFrom(0).text || ''
      const text = [stdout.trim(), stderr.trim()].filter(Boolean).join('\n')
      if (outcome.exitCode !== 0) {
        const failure = new Error(text || `La commande a échoué avec le code ${String(outcome.exitCode)}.`)
        failure.output = text
        throw failure
      }
      return options.stdoutOnly ? stdout.trim() : text
    } finally {
      if (operationHandle === handle) operationHandle = undefined
    }
  }

  async function queryStatus(force = false) {
    const now = Date.now()
    if (!force && cachedStatus && now - cachedStatusAt < 900) return cachedStatus
    let devices = ''
    try {
      devices = await collectText([adb, 'devices'], { stdoutOnly: true })
    } catch (error) {
      cachedStatus = {
        connected: false,
        booted: false,
        serial: null,
        avdName,
        error: errorMessage(error),
      }
      cachedStatusAt = now
      return cachedStatus
    }
    const candidates = [...devices.matchAll(/^(emulator-\d+)\s+(device|offline)\s*$/gmu)]
    for (const candidate of candidates) {
      const serial = candidate[1]
      if (candidate[2] !== 'device') continue
      try {
        const currentAvd = await collectText(
          [adb, '-s', serial, 'shell', 'getprop', 'ro.boot.qemu.avd_name'],
          { stdoutOnly: true },
        )
        if (currentAvd.trim() !== avdName) continue
        const completed = await collectText(
          [adb, '-s', serial, 'shell', 'getprop', 'sys.boot_completed'],
          { stdoutOnly: true },
        )
        cachedStatus = {
          connected: true,
          booted: completed.trim() === '1',
          serial,
          avdName,
          error: null,
        }
        cachedStatusAt = now
        return cachedStatus
      } catch {
        // This serial may still be booting; keep looking for the configured AVD.
      }
    }
    cachedStatus = { connected: false, booted: false, serial: null, avdName, error: null }
    cachedStatusAt = now
    return cachedStatus
  }

  async function captureScreen(signal) {
    if (capturePromise) return capturePromise
    capturePromise = (async () => {
      const status = await queryStatus(true)
      if (!status.connected || !status.booted || !status.serial) {
        throw new Error("L'émulateur Android n'est pas encore prêt.")
      }
      return collectBinary(
        [adb, '-s', status.serial, 'exec-out', 'screencap', '-p'],
        { signal },
      )
    })()
    try {
      return await capturePromise
    } finally {
      capturePromise = undefined
    }
  }

  function startOperation(kind, label, task) {
    if (operation.status === 'running') {
      throw new Error(`Une opération est déjà en cours : ${operation.label}.`)
    }
    const id = operation.id + 1
    operation = {
      id,
      kind,
      label,
      status: 'running',
      message: `${label} en cours…`,
      output: '',
      startedAt: new Date().toISOString(),
      finishedAt: null,
    }
    void task((text) => {
      if (operation.id === id && text) operation.output = `${operation.output}${operation.output ? '\n' : ''}${text}`
    }).then((message) => {
      if (operation.id !== id) return
      operation = {
        ...operation,
        status: 'success',
        message: message || `${label} terminé.`,
        finishedAt: new Date().toISOString(),
      }
      cachedStatusAt = 0
    }).catch((error) => {
      if (operation.id !== id) return
      const output = typeof error?.output === 'string' ? error.output : ''
      operation = {
        ...operation,
        status: 'error',
        message: errorMessage(error),
        output: output || operation.output,
        finishedAt: new Date().toISOString(),
      }
      cachedStatusAt = 0
    })
    return publicOperation(operation)
  }

  async function startEmulator(append) {
    const status = await queryStatus(true)
    if (status.connected) return status.booted ? 'Émulateur déjà prêt.' : 'Émulateur déjà en démarrage.'
    if (emulatorHandle) return 'Le processus de l’émulateur est déjà lancé.'
    const handle = ctx.subprocess.spawn({
      argv: [emulator, '-avd', avdName],
      cwd: workspace,
      env: emulatorEnv,
      graceMs: 5000,
      stdio: {
        stdin: 'ignore',
        stdout: { maxBytes: 64 * 1024 },
        stderr: { maxBytes: 64 * 1024 },
      },
    })
    emulatorHandle = handle
    append(`AVD lancé : ${avdName}`)
    void handle.done.then(
      (outcome) => {
        if (outcome.exitCode !== 0) console.error(`Android emulator exited with code ${String(outcome.exitCode)}.`)
      },
      (error) => { console.error('Android emulator failed to start.', error) },
    ).then(() => {
      if (emulatorHandle === handle) emulatorHandle = undefined
      cachedStatusAt = 0
    })
    return `Émulateur ${avdName} lancé ; le démarrage Android continue en arrière-plan.`
  }

  async function buildDebug(append) {
    const output = await collectText(
      [cmd, '/d', '/s', '/c', 'gradlew.bat :app:assembleDebug --console=plain'],
      { trackOperation: true },
    )
    append(output)
    return 'Build debug terminé.'
  }

  async function installAndLaunch(append) {
    const status = await queryStatus(true)
    if (!status.booted || !status.serial) {
      throw new Error("L’émulateur FloraPin configuré n'est pas encore prêt.")
    }
    try {
      await collectText([adb, '-s', status.serial, 'shell', 'pm', 'trim-caches', '2G'])
    } catch {
      // Cache trimming is best-effort; Gradle reports the authoritative install result.
    }
    const install = await collectText(
      [cmd, '/d', '/s', '/c', 'gradlew.bat :app:installDebug --console=plain'],
      { trackOperation: true, env: { ANDROID_SERIAL: status.serial } },
    )
    append(install)
    const launch = await collectText([adb, '-s', status.serial, 'shell', 'am', 'start', '-n', component], { trackOperation: true })
    append(launch)
    return 'FloraPin debug est installé et lancé dans l’émulateur.'
  }

  async function launchApp(append) {
    const status = await queryStatus(true)
    if (!status.serial) throw new Error("Aucun émulateur Android n'est connecté.")
    await collectText([adb, '-s', status.serial, 'shell', 'am', 'force-stop', applicationId], { trackOperation: true })
    const output = await collectText([adb, '-s', status.serial, 'shell', 'am', 'start', '-n', component], { trackOperation: true })
    append(output)
    return 'FloraPin debug a été relancé.'
  }

  async function stopEmulator(append) {
    const status = await queryStatus(true)
    if (!status.serial) return 'Aucun émulateur Android à arrêter.'
    const output = await collectText([adb, '-s', status.serial, 'emu', 'kill'], { trackOperation: true })
    append(output)
    return 'Arrêt de l’émulateur demandé.'
  }

  async function sendInput(input) {
    const status = await queryStatus(true)
    if (!status.serial) throw new Error("Aucun émulateur Android n'est connecté.")
    if (input.action === 'tap') {
      const x = Number(input.x)
      const y = Number(input.y)
      if (!Number.isInteger(x) || !Number.isInteger(y) || x < 0 || y < 0 || x > 10000 || y > 10000) {
        throw new Error('Coordonnées tactiles invalides.')
      }
      await collectText([adb, '-s', status.serial, 'shell', 'input', 'tap', String(x), String(y)])
      return
    }
    const key = input.action === 'back' ? '4' : input.action === 'home' ? '3' : null
    if (!key) throw new Error('Action Android inconnue.')
    await collectText([adb, '-s', status.serial, 'shell', 'input', 'keyevent', key])
  }

  const actions = {
    'start-emulator': () => startOperation('emulator', 'Démarrage de l’émulateur', startEmulator),
    'build': () => startOperation('build', 'Build debug', buildDebug),
    'install-launch': () => startOperation('install', 'Installation et lancement', installAndLaunch),
    'launch': () => startOperation('launch', 'Relance de FloraPin', launchApp),
    'stop-emulator': () => startOperation('stop', 'Arrêt de l’émulateur', stopEmulator),
  }

  const routes = [
    {
      kind: 'exact',
      path: `${API_ROOT}/status`,
      handler: async (req, res) => {
        if (req.method !== 'GET') return methodNotAllowed(res, ['GET'])
        try {
          const emulatorStatus = await queryStatus()
          json(res, 200, { ok: true, emulator: emulatorStatus, operation: publicOperation(operation) })
        } catch (error) {
          json(res, 500, { ok: false, error: errorMessage(error), operation: publicOperation(operation) })
        }
      },
    },
    {
      kind: 'exact',
      path: `${API_ROOT}/config`,
      handler: async (req, res) => {
        if (req.method === 'GET') {
          return json(res, 200, { ok: true, config: publicSettings(), writable: ctx.settings.writable })
        }
        if (req.method !== 'POST') return methodNotAllowed(res, ['GET', 'POST'])
        try {
          const body = await readJson(req)
          const patch = {}
          for (const field of SETTING_FIELDS) {
            if (!(field in body)) continue
            if (typeof body[field] !== 'string' || body[field].trim().length === 0) {
              throw new Error(`Le champ ${field} doit être renseigné.`)
            }
            patch[field] = body[field].trim()
          }
          if (Object.keys(patch).length === 0) throw new Error('Aucun réglage valide à enregistrer.')
          await ctx.settings.update(SETTINGS_NAMESPACE, patch)
          cachedStatusAt = 0
          json(res, 200, { ok: true, config: publicSettings(), writable: ctx.settings.writable })
        } catch (error) {
          json(res, 400, { ok: false, error: errorMessage(error) })
        }
      },
    },
    {
      kind: 'exact',
      path: `${API_ROOT}/action`,
      handler: async (req, res) => {
        if (req.method !== 'POST') return methodNotAllowed(res, ['POST'])
        try {
          const body = await readJson(req)
          const action = typeof body.action === 'string' ? actions[body.action] : undefined
          if (!action) return json(res, 400, { ok: false, error: 'Action inconnue.' })
          json(res, 202, { ok: true, operation: action() })
        } catch (error) {
          json(res, 409, { ok: false, error: errorMessage(error), operation: publicOperation(operation) })
        }
      },
    },
    {
      kind: 'exact',
      path: `${API_ROOT}/input`,
      handler: async (req, res) => {
        if (req.method !== 'POST') return methodNotAllowed(res, ['POST'])
        try {
          await sendInput(await readJson(req))
          json(res, 200, { ok: true })
        } catch (error) {
          json(res, 400, { ok: false, error: errorMessage(error) })
        }
      },
    },
    {
      kind: 'exact',
      path: `${API_ROOT}/screenshot`,
      handler: async (req, res) => {
        if (req.method !== 'GET') return methodNotAllowed(res, ['GET'])
        try {
          const png = await captureScreen()
          res.statusCode = 200
          res.setHeader('content-type', 'image/png')
          res.setHeader('content-length', String(png.length))
          res.setHeader('cache-control', 'no-store, max-age=0')
          res.end(png)
        } catch (error) {
          json(res, 503, { ok: false, error: errorMessage(error) })
        }
      },
    },
  ]
  for (const route of routes) ctx.effect(() => ctx.webServer.register(route), `florapin-android-emulator:${route.path}`)

  ctx.tools.register(defineTool({
    name: 'android_emulator_screenshot',
    description: "Capture l'écran actuel de l'émulateur Android FloraPin et joint l'image directement à la conversation.",
    parameters: {},
    output: {
      schema: {
        type: 'object',
        additionalProperties: false,
        properties: {
          image: {
            type: 'object',
            additionalProperties: false,
            required: true,
            properties: {
              attachmentId: { type: 'string', required: true },
              mediaType: { type: 'string', enum: ['image/png'], required: true },
              bytes: { type: 'integer', required: true },
              width: { type: 'integer', required: true },
              height: { type: 'integer', required: true },
              name: { type: 'string' },
              originalDimensions: {
                type: 'object',
                additionalProperties: false,
                properties: {
                  width: { type: 'integer', required: true },
                  height: { type: 'integer', required: true },
                },
              },
            },
          },
        },
      },
      render(_args, value) {
        const ref = {
          attachmentId: value.image.attachmentId,
          mediaType: value.image.mediaType,
          bytes: value.image.bytes,
          width: value.image.width,
          height: value.image.height,
          ...(value.image.name ? { name: value.image.name } : {}),
          ...(value.image.originalDimensions ? { originalDimensions: value.image.originalDimensions } : {}),
        }
        return [
          { type: 'text', text: `Capture de l'émulateur Android (${ref.width}×${ref.height}px).` },
          { type: 'image', attachment: ref },
        ]
      },
    },
    isConcurrencySafe: () => false,
    async execute(_args, exec) {
      const attachments = ctx.get('attachments')
      if (!attachments) throw new Error("Le stockage d'images du Harness n'est pas disponible.")
      const data = await captureScreen(exec.signal)
      const ref = await attachments.saveImage({
        data: new Uint8Array(data),
        mediaType: 'image/png',
        name: `florapin-emulator-${new Date().toISOString().replace(/[:.]/gu, '-')}.png`,
      })
      return {
        image: {
          attachmentId: ref.attachmentId,
          mediaType: ref.mediaType,
          bytes: ref.bytes,
          width: ref.width,
          height: ref.height,
          ...(ref.name ? { name: ref.name } : {}),
          ...(ref.originalDimensions ? { originalDimensions: { ...ref.originalDimensions } } : {}),
        },
      }
    },
    presentCall() {
      return { card: 'generic', title: "Capturer l'émulateur Android", kind: 'read' }
    },
  }))

  ctx.effect(() => () => {
    operationHandle?.terminate()
    emulatorHandle?.terminate()
  }, 'florapin-android-emulator:process-cleanup')
}
