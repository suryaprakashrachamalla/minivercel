import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom'
import { Layout } from './components/Layout'
import { Loading } from './components/ui'
import { useAuth } from './context/AuthContext'
import { AuthCallback } from './pages/AuthCallback'
import { DeploymentDetail } from './pages/DeploymentDetail'
import { Deployments } from './pages/Deployments'
import { ImportProject } from './pages/ImportProject'
import { Login, Register } from './pages/Login'
import { Overview } from './pages/Overview'
import { ProjectDeployments, ProjectEnv, ProjectLayout, ProjectOverview, ProjectSettingsTab } from './pages/Project'
import { Settings } from './pages/Settings'

/** Everything inside requires a signed-in user; others are sent to the login page. */
function Protected() {
  const { user, loading } = useAuth()
  const location = useLocation()
  if (loading) return <Loading />
  if (!user) return <Navigate to="/login" replace state={{ from: location.pathname }} />
  return <Outlet />
}

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<Login />} />
      <Route path="/register" element={<Register />} />
      <Route path="/auth/callback" element={<AuthCallback />} />
      <Route element={<Protected />}>
        <Route element={<Layout />}>
          <Route index element={<Overview />} />
          <Route path="projects" element={<Navigate to="/" replace />} />
          <Route path="projects/import" element={<ImportProject />} />
          <Route path="projects/:projectId" element={<ProjectLayout />}>
            <Route index element={<ProjectOverview />} />
            <Route path="deployments" element={<ProjectDeployments />} />
            <Route path="env" element={<ProjectEnv />} />
            <Route path="settings" element={<ProjectSettingsTab />} />
          </Route>
          <Route path="deployments" element={<Deployments />} />
          <Route path="deployments/:deploymentId" element={<DeploymentDetail />} />
          <Route path="settings" element={<Settings />} />
        </Route>
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  )
}
