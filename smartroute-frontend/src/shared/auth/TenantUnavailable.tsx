import { useSignOut } from './useSignOut'

const TENANT_UNAVAILABLE_MESSAGE =
  'Seu usuário não está vinculado a uma transportadora ativa. Fale com o administrador.'

export function TenantUnavailable() {
  const signOut = useSignOut()
  return (
    <section className="card narrow">
      <p className="alert warning" role="alert">
        {TENANT_UNAVAILABLE_MESSAGE}
      </p>
      <button type="button" className="button" onClick={signOut}>
        Sair da conta
      </button>
    </section>
  )
}
