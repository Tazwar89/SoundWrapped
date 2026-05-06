import React, { createContext, useContext, useState, useEffect, ReactNode } from 'react'
import { api } from '../services/api'
import toast from 'react-hot-toast'

export interface User {
  id: string
  username: string
  fullName: string
  followers: number
  following: number
  profileImage?: string
  accountAgeYears?: number
  platform: 'soundcloud'
}

interface AuthContextType {
  user: User | null
  isLoading: boolean
  isAuthenticated: boolean
  needsReAuth: boolean
  login: (platform: 'soundcloud') => Promise<void>
  logout: () => void
  refreshUserData: () => Promise<void>
}

const AuthContext = createContext<AuthContextType | undefined>(undefined)

export const useAuth = () => {
  const context = useContext(AuthContext)

  if (context === undefined)
    throw new Error('useAuth must be used within an AuthProvider')

  return context
}

interface AuthProviderProps {
  children: ReactNode
}

export const AuthProvider: React.FC<AuthProviderProps> = ({ children }) => {
  const [user, setUser] = useState<User | null>(null)
  const [isLoading, setIsLoading] = useState(true)
  const [needsReAuth, setNeedsReAuth] = useState(false)

  const isAuthenticated = !!user

  const login = async (_platform: 'soundcloud') => {
    try {
      setIsLoading(true)

      // Fetch OAuth URL from backend — client ID never touches the frontend
      const response = await api.get('/auth/soundcloud/url')
      // Redirect to SoundCloud OAuth
      window.location.href = response.data.authUrl
    }

    catch (error) {
      console.error('Login error:', error)
      toast.error('Failed to initiate login')
      setIsLoading(false)
    }
  }

  const logout = () => {
    setUser(null)
    localStorage.removeItem('user')
    localStorage.removeItem('accessToken')
    toast.success('Logged out successfully')
  }

  const refreshUserData = async () => {
    try {
      // Real API call to get user profile
      const response = await api.get('/soundcloud/profile')
      const profileData = response.data

      const userData: User = {
        id: profileData.id?.toString() || '',
        username: profileData.username || '',
        fullName: profileData.full_name || '',
        followers: profileData.followers_count || 0,
        following: profileData.followings_count || 0,
        profileImage: profileData.avatar_url,
        accountAgeYears: profileData.accountAgeYears || 0,
        platform: 'soundcloud'
      }

      setUser(userData)
      setNeedsReAuth(false)
      localStorage.setItem('user', JSON.stringify(userData))
    }

    catch (error) {
      console.error('Failed to refresh user data:', error)
      /*
      Don't set needsReAuth here — this is called proactively
      and may fail for valid reasons (e.g. network issues).
      We'll check auth status more thoroughly in the main auth
      check on app load.
      */
     setNeedsReAuth(true)
    }
  }

  useEffect(() => {
    const checkAuthStatus = async () => {
      try {
        // Check if user data exists in localStorage
        const savedUser = localStorage.getItem('user')

        if (savedUser) {
          setUser(JSON.parse(savedUser))
        }

        else
          // Only refresh user data if no saved user exists
          await refreshUserData()

          if (!user)
            setNeedsReAuth(true)
      }

      catch (error) {
        console.error('Auth check failed:', error)
        // Clear invalid user data
        localStorage.removeItem('user')
        localStorage.removeItem('accessToken')
        setUser(null)
        setNeedsReAuth(true)
      }

      finally {
        setIsLoading(false)
      }
    }

    checkAuthStatus()
  }, [])

  const value: AuthContextType = {
    user,
    isLoading,
    isAuthenticated,
    login,
    logout,
    refreshUserData,
    needsReAuth
  }

  return (
    <AuthContext.Provider value={value}>
      {children}
    </AuthContext.Provider>
  )
}