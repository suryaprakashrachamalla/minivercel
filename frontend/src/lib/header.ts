import { createContext, useContext, useEffect } from 'react'

export interface HeaderProject {
  id: string
  name: string
}

export const HeaderContext = createContext<(project: HeaderProject | null) => void>(() => {})

/**
 * Pages inside a project call this so the top bar shows "you / project" and the project tabs.
 * Leaving the page clears it again.
 */
export function useHeaderProject(project: HeaderProject | null) {
  const set = useContext(HeaderContext)
  const id = project?.id
  const name = project?.name
  useEffect(() => {
    set(id && name ? { id, name } : null)
    return () => set(null)
  }, [set, id, name])
}
