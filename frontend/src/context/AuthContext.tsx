import { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import { api, setUnauthorizedHandler, tokenStore } from '../lib/api'
import type { AuthResponse, User } from '../lib/api'

interface AuthState {
  user: User | null
  /** True until the stored token has been checked against the server. */
  loading: boolean
  signIn: (response: AuthResponse) => void
  signInWithToken: (token: string) => Promise<void>
  signOut: () => Promise<void>
}

const AuthContext = createContext<AuthState | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null)
  // Only a stored token needs checking; without one there is nothing to wait for.
  const [loading, setLoading] = useState(() => tokenStore.get() !== null)

  const clear = useCallback(() => {
    tokenStore.clear()
    setUser(null)
  }, [])

  useEffect(() => {
    // Any 401 from the API means the token expired or was revoked: drop it and show the login page.
    setUnauthorizedHandler(clear)
    if (!tokenStore.get()) return
    api
      .me()
      .then(setUser)
      .catch(clear)
      .finally(() => setLoading(false))
  }, [clear])

  const value = useMemo<AuthState>(
    () => ({
      user,
      loading,
      signIn: (response) => {
        tokenStore.set(response.accessToken)
        setUser(response.user)
      },
      signInWithToken: async (token) => {
        tokenStore.set(token)
        setUser(await api.me())
      },
      signOut: async () => {
        try {
          await api.logout()
        } catch {
          // Signing out locally must work even if the server cannot be reached.
        }
        clear()
      },
    }),
    [user, loading, clear],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth(): AuthState {
  const context = useContext(AuthContext)
  if (!context) throw new Error('useAuth must be used inside AuthProvider')
  return context
}
