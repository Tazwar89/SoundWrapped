import axios from 'axios'

export const API_URL = (import.meta as any).env?.VITE_API_BASE_URL || 'http://localhost:8080/api'

export const api = axios.create({ baseURL: API_URL, timeout: 60000 })

api.interceptors.request.use((config) => {
  const session = localStorage.getItem('session')
  if (session) config.headers.Authorization = `Bearer ${session}`
  return config
})

api.interceptors.response.use(undefined, (error) => {
  if (error.response?.status === 401) localStorage.removeItem('session')
  return Promise.reject(error)
})

export default api