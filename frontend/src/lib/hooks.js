import { useCallback, useEffect, useRef, useState } from 'react'

/** Fetch now and then every `interval` ms. Keeps the last good data when a poll fails. */
export function usePoll(fn, interval = 5000) {
  const [state, setState] = useState({ data: null, error: null, loading: true })
  const fnRef = useRef(fn)
  fnRef.current = fn
  const seq = useRef(0)

  const refetch = useCallback(async () => {
    const id = ++seq.current
    try {
      const data = await fnRef.current()
      if (id === seq.current) setState({ data, error: null, loading: false })
    } catch (error) {
      if (id === seq.current) setState((s) => ({ data: s.data, error, loading: false }))
    }
  }, [])

  useEffect(() => {
    refetch()
    const t = interval ? setInterval(refetch, interval) : null
    return () => { seq.current++; clearInterval(t) }
  }, [refetch, interval])

  return { ...state, refetch }
}

export function useNow(interval = 1000) {
  const [now, setNow] = useState(Date.now())
  useEffect(() => {
    const t = setInterval(() => setNow(Date.now()), interval)
    return () => clearInterval(t)
  }, [interval])
  return now
}

export function useHashRoute() {
  const read = () => window.location.hash.replace(/^#\/?/, '')
  const [route, setRoute] = useState(read)
  useEffect(() => {
    const on = () => setRoute(read())
    window.addEventListener('hashchange', on)
    return () => window.removeEventListener('hashchange', on)
  }, [])
  return route
}
