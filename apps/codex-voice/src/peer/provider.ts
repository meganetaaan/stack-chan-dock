import { isIPv4 } from 'node:net'

export function privateAddress(address: string): boolean {
  return isIPv4(address) && /^(192\.168\.|10\.|172\.(1[6-9]|2\d|3[01])\.)/.test(address)
}

export function lanSdp(sdp: string, localAddress?: string): string {
  let candidates = 0
  const lines = sdp.split(/\r\n|\r|\n/).filter(line => {
    if (!/^\s*a=candidate:/i.test(line)) return true
    const fields = line.split(/\s+/)
    const address = fields[4]
    if (!address || !privateAddress(address) || (localAddress && localAddress !== address) ||
        fields[2]?.toLowerCase() !== 'udp' || fields[6] !== 'typ' || fields[7] !== 'host') return false
    candidates++
    return true
  })
  if (!candidates) throw new Error('Missing private UDP host candidate')
  return lines.join('\r\n')
}

export async function dockSocketUrl(origin: URL, token: string, signal: AbortSignal): Promise<URL> {
  if (origin.protocol !== 'https:' || origin.pathname !== '/' || origin.username || origin.password ||
      origin.search || origin.hash) throw new Error('Dock provider requires a plain HTTPS origin')
  const response = await fetch(new URL('/provider/v1/ticket', origin), {
    method: 'POST', redirect: 'error', headers: { Authorization: 'Bearer ' + token },
    signal: AbortSignal.any([signal, AbortSignal.timeout(10000)]),
  })
  if (!response.ok) {
    await response.body?.cancel()
    throw new Error('Provider ticket HTTP ' + response.status)
  }
  const body = await response.json()
  if (typeof body?.ticket !== 'string' || !body.ticket) throw new Error('Invalid provider ticket')
  const url = new URL('/provider/v1/dock', origin)
  url.protocol = 'wss:'
  url.searchParams.set('ticket', body.ticket)
  return url
}
