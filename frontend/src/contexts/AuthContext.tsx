import React, { createContext, useContext, useEffect, useState } from 'react'
import { api } from '../services/api'

interface User { username: string; profileImage?: string }
interface Auth {
  user: User | null
  isLoading: boolean
  isAuthenticated: boolean
  login: () => Promise<void>
  logout: () => Promise<void>
}

const AuthContext = createContext<Auth | undefined>(undefined)

export const useAuth = () => {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth must be used within an AuthProvider')
  return ctx
}

const sha256 = async (text: string) => {
  const bytes = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text))
  return btoa(String.fromCharCode(...new Uint8Array(bytes)))
    .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}

// Module-level so React StrictMode can't spend the one-time code twice
let startup: Promise<User | null> | null = null

const loadUser = async (): Promise<User | null> => {
  const code = new URLSearchParams(window.location.hash.slice(1)).get('code')
  if (code) {
    window.history.replaceState({}, '', '/')
    const nonce = sessionStorage.getItem('nonce')
    const { data } = await api.post('/auth/exchange', { code, nonce })
    localStorage.setItem('session', data.session)
  }
  if (!localStorage.getItem('session')) return null
  return (await api.get('/me')).data
}

export const AuthProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [user, setUser] = useState<User | null>(null)
  const [isLoading, setIsLoading] = useState(true)

  useEffect(() => {
    startup ??= loadUser()
    startup.then(setUser).catch(() => setUser(null)).finally(() => setIsLoading(false))
  }, [])

  const login = async () => {
    const nonce = crypto.randomUUID()
    sessionStorage.setItem('nonce', nonce)
    const { data } = await api.get('/auth/login', { params: { challenge: await sha256(nonce) } })
    window.location.href = data.url
  }

  const logout = async () => {
    await api.post('/auth/logout').catch(() => {})
    localStorage.removeItem('session')
    window.location.href = '/'
  }

  return (
    <AuthContext.Provider value={{ user, isLoading, isAuthenticated: !!user, login, logout }}>
      {children}
    </AuthContext.Provider>
  )
}