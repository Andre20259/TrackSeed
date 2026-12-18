import { afterEach, describe, expect, it, vi } from 'vitest'
import { connectTrack } from '@/api'

class FakeSocket {
  static all: FakeSocket[] = []
  onopen: (() => void) | null = null
  onmessage: ((e: { data: string }) => void) | null = null
  onclose: ((e: { code: number }) => void) | null = null
  constructor(public url: string) {
    FakeSocket.all.push(this)
  }
  close() {}
}

describe('connectTrack', () => {
  afterEach(() => {
    vi.useRealTimers()
    vi.unstubAllGlobals()
    FakeSocket.all = []
  })

  it('reconnects after a dropped connection, but not when the track does not exist', () => {
    vi.useFakeTimers()
    vi.stubGlobal('WebSocket', FakeSocket)
    const gone = vi.fn<() => void>()
    connectTrack('t1', () => {}, () => {}, gone)

    FakeSocket.all[0]!.onclose!({ code: 1006 }) // connection lost
    vi.advanceTimersByTime(600)
    expect(FakeSocket.all).toHaveLength(2)

    FakeSocket.all[1]!.onclose!({ code: 4404 }) // the server: no such track
    vi.advanceTimersByTime(20_000)
    expect(FakeSocket.all).toHaveLength(2)
    expect(gone).toHaveBeenCalledOnce()
  })
})
