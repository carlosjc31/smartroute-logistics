import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useQuery } from '@tanstack/react-query'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { useAuth, type AuthContextProps } from 'react-oidc-context'
import { request } from '../api/client'
import { Layout } from '../layout/Layout'
import { jsonResponse, mockFetch, renderRoute } from '../../test/utils'

vi.mock('react-oidc-context', () => ({ useAuth: vi.fn() }))

const signoutRedirect = vi.fn().mockResolvedValue(undefined)
const MESSAGE = 'Seu usuário não está vinculado a uma transportadora ativa. Fale com o administrador.'

function Page() {
  const trips = useQuery({ queryKey: ['trips'], queryFn: () => request<{ items: unknown[] }>('/api/v1/trips') })
  return <p>{trips.isSuccess ? 'lista de viagens' : 'carregando'}</p>
}

const renderPanel = () =>
  renderRoute('/', [{ path: '/', element: <Layout />, children: [{ index: true, element: <Page /> }] }])

describe('TenantUnavailable', () => {
  beforeEach(() => {
    signoutRedirect.mockClear()
    vi.mocked(useAuth).mockReturnValue({
      isAuthenticated: true,
      user: { profile: { sub: 'u1', preferred_username: 'semvinculo.dev' } },
      signoutRedirect,
    } as unknown as AuthContextProps)
  })

  // @req TEN-030
  it('mostra a mensagem no lugar do conteúdo e permite sair', async () => {
    const calls = mockFetch(() =>
      jsonResponse({ type: 'urn:smartroute:problem:tenant-unavailable', title: 'Transportadora indisponível', detail: MESSAGE }, 403),
    )

    renderPanel()

    expect(await screen.findByRole('alert')).toHaveTextContent(MESSAGE)
    expect(screen.queryByText('carregando')).not.toBeInTheDocument()
    expect(calls).toHaveLength(1)
    await userEvent.click(screen.getByRole('button', { name: 'Sair da conta' }))
    expect(signoutRedirect).toHaveBeenCalledOnce()
  })

  // @req TEN-030
  it('um 403 de perfil não é confundido com a falta de transportadora', async () => {
    mockFetch(() => jsonResponse({ title: 'Acesso negado', detail: 'Seu perfil não permite.' }, 403))

    renderPanel()

    expect(await screen.findByText('carregando')).toBeInTheDocument()
    expect(screen.queryByText(MESSAGE)).not.toBeInTheDocument()
  })

  it('mostra o conteúdo quando a API responde', async () => {
    mockFetch(() => jsonResponse({ items: [] }))

    renderPanel()

    expect(await screen.findByText('lista de viagens')).toBeInTheDocument()
  })
})
