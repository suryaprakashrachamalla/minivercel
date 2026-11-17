import { useEffect, useRef } from 'react'
import { useNavigate } from 'react-router-dom'
import { Loading } from '../components/ui'
import { useAuth } from '../context/AuthContext'

/**
 * Landing page after "Continue with GitHub". The API puts the access token in the URL
 * fragment (after #), which the browser keeps to itself and never sends to a server.
 */
export function AuthCallback() {
  const { signInWithToken } = useAuth()
  const navigate = useNavigate()
  const handled = useRef(false)

  useEffect(() => {
    if (handled.current) return
    handled.current = true
    const token = new URLSearchParams(window.location.hash.replace(/^#/, '')).get('token')
    // Remove the token from the address bar and history straight away.
    window.history.replaceState(null, '', '/auth/callback')
    if (!token) {
      navigate('/login?error=github_failed', { replace: true })
      return
    }
    signInWithToken(token)
      .then(() => navigate('/', { replace: true }))
      .catch(() => navigate('/login?error=github_failed', { replace: true }))
  }, [navigate, signInWithToken])

  return <Loading />
}
