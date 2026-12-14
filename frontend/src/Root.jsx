import { useSyncExternalStore } from 'react'
import App from './App.jsx'
import PersonalWorkspaceOnboarding from './PersonalWorkspaceOnboarding.jsx'

// Hash routes, so the static nginx setup needs no rewrite rules.
function subscribeToHash(onChange) {
  window.addEventListener('hashchange', onChange)
  return () => window.removeEventListener('hashchange', onChange)
}

function Root() {
  const hash = useSyncExternalStore(subscribeToHash, () => window.location.hash)
  return hash === '#/onboarding' ? <PersonalWorkspaceOnboarding /> : <App />
}

export default Root
