import { createApi, fetchBaseQuery } from '@reduxjs/toolkit/query/react'
import type { BaseQueryFn, FetchArgs, FetchBaseQueryError } from '@reduxjs/toolkit/query/react'

export interface Credentials {
  username: string
  password: string
}

export interface CurrentUser {
  id: number
  username: string
}

export const positions = ['DIRECTOR', 'HEAD_OF_DIVISION', 'LEAD_DEVELOPER']
export const statuses = ['HIRED', 'RECOMMENDED_FOR_PROMOTION', 'REGULAR']
export const organizationTypes = [
  'PUBLIC',
  'GOVERNMENT',
  'TRUST',
  'PRIVATE_LIMITED_COMPANY',
  'OPEN_JOINT_STOCK_COMPANY',
]
export const colors = ['BLACK', 'BLUE', 'ORANGE', 'WHITE', 'BROWN']
export const countries = ['RUSSIA', 'UNITED_KINGDOM', 'SPAIN', 'ITALY']

export interface Coordinates {
  id: number
  x: number
  y: number
}

export interface Location {
  id: number
  x: number
  y: number
  z: number
}

export interface Address {
  id: number
  street: string
  town: Location | null
}

export interface Organization {
  id: number
  full_name: string
  annual_turnover: number
  employees_count: number
  rating: number
  type: string | null
  official_address: Address
  postal_address: Address
}

export interface Person {
  id: number
  eye_color: string | null
  hair_color: string
  location: Location
  birthday: string
  weight: number
  nationality: string
}

export interface Worker {
  id: number
  creator_id: number
  name: string
  coordinates: Coordinates
  creation_date: string
  organization: Organization | null
  salary: number
  rating: number
  start_date: string
  position: string | null
  status: string | null
  person: Person | null
}

export interface Page<T> {
  items: T[]
  page: number
  page_size: number
  total_items: number
}

export interface ListParams {
  page: number
  page_size: number
  sort_by?: string
  sort_order?: string
}

export interface WorkerListParams extends ListParams {
  name?: string
  position?: string
  status?: string
}

export interface PersonListParams extends ListParams {
  eye_color?: string
  hair_color?: string
  nationality?: string
}

export interface OrganizationListParams extends ListParams {
  full_name?: string
  type?: string
}

export interface PersonWriteRequest {
  eye_color: string | null
  hair_color: string
  location: LocationFields | IdRef
  birthday: string
  weight: number
  nationality: string
}

export interface IdRef {
  id: number
}

export interface LocationFields {
  x: number
  y: number
  z: number
}

export interface AddressRequest {
  street: string
  town: LocationFields | IdRef | null
}

export interface OrganizationRequest {
  full_name: string
  annual_turnover: number
  employees_count: number
  rating: number
  type: string | null
  official_address?: AddressRequest
  official_address_id?: number
  postal_address?: AddressRequest
  postal_address_id?: number
}

export interface WorkerRequest {
  name: string
  coordinates: { x: number; y: number } | IdRef
  salary: number
  rating: number
  start_date: string
  position: string | null
  status: string | null
  person: PersonWriteRequest | IdRef | null
  organization_id?: number | null
  organization?: OrganizationRequest
}

export interface ImportResult {
    operation_id: number
    status: 'IN_PROGRESS' | 'SUCCESS' | 'FAILED'
    added_count: number | null
    record: number | null
    message?: string
    errors?: { field: string; code?: string; message: string }[]
}

export interface ImportOperation {
  has_file: boolean
  id: number
  status: 'IN_PROGRESS' | 'SUCCESS' | 'FAILED'
  username: string
  added_count: number | null
}

interface CsrfTokenResponse {
  csrf_token: string
}

interface IdResponse {
  id: number
}

interface CountResponse {
  count: number
}

interface CreateWorkerResponse {
  id: number
  organization_id: number | null
}

// Списки для выбора существующих объектов: сервер отдаёт не больше 100 за раз.
export const choiceParams: ListParams = { page: 1, page_size: 100 }

export const dataTags = ['Worker', 'Coordinates', 'Location', 'Address', 'Organization', 'Person'] as const

const rawBaseQuery = fetchBaseQuery({ baseUrl: '/api/v1', credentials: 'include' })

// Токен текущей сессии хранится только в памяти. Сервер меняет его после входа и выхода,
// поэтому тогда он сбрасывается и перед следующим изменяющим запросом запрашивается заново.
let csrfToken: string | null = null

const baseQuery: BaseQueryFn<string | FetchArgs, unknown, FetchBaseQueryError> = async (
  args,
  queryApi,
  extraOptions,
) => {
  const request = typeof args === 'string' ? { url: args } : args
  if (!request.method || request.method === 'GET') {
    return checkSession(await rawBaseQuery(request, queryApi, extraOptions))
  }

  if (!csrfToken) {
    const csrf = await rawBaseQuery('/auth/csrf', queryApi, extraOptions)
    if (csrf.error) {
      return csrf
    }
    csrfToken = (csrf.data as CsrfTokenResponse).csrf_token
  }

  const result = await rawBaseQuery(
    { ...request, headers: { ...request.headers, 'X-CSRF-Token': csrfToken } },
    queryApi,
    extraOptions,
  )
  if (result.error?.status === 403 || request.url === '/auth/login' || request.url === '/auth/logout') {
    csrfToken = null
  }
  return checkSession(result)

  // Сессия могла закончиться: перечитываем её, чтобы приложение вернулось к экрану входа.
  function checkSession(result: Awaited<ReturnType<typeof rawBaseQuery>>) {
    if (result.error?.status === 401 && request.url !== '/auth/session') {
      queryApi.dispatch(api.util.invalidateTags(['Session']))
    }
    return result
  }
}

export const api = createApi({
  baseQuery,
  tagTypes: ['Session', 'Import', ...dataTags],
  endpoints: (build) => ({
    listImports: build.query<Page<ImportOperation>, ListParams & { viewer: number }>({
      query: (params) => ({ url: '/imports', params: {
        page: params.page, page_size: params.page_size, sort_order: 'desc',
      } }),
      providesTags: ['Import'],
    }),
      importWorkers: build.mutation<ImportResult, { file: File; format: string }>({
          query: ({ file, format }) => ({
              url: '/imports',
              params: { format },
              method: 'POST',
              headers: { 'Content-Type': 'application/octet-stream' },
              body: file,
          }),
          invalidatesTags: ['Import', ...dataTags],
      }),
    getSession: build.query<CurrentUser, void>({
      query: () => '/auth/session',
      providesTags: ['Session'],
    }),
    register: build.mutation<IdResponse, Credentials>({
      query: (body) => ({ url: '/auth/register', method: 'POST', body }),
    }),
    login: build.mutation<CurrentUser, Credentials>({
      query: (body) => ({ url: '/auth/login', method: 'POST', body }),
      invalidatesTags: (_result, error) => (error ? [] : ['Session']),
    }),
    logout: build.mutation<void, void>({
      query: () => ({ url: '/auth/logout', method: 'POST' }),
      invalidatesTags: (_result, error) => (error ? [] : ['Session']),
    }),
    listWorkers: build.query<Page<Worker>, WorkerListParams>({
      query: (params) => ({ url: '/workers', params }),
      providesTags: ['Worker'],
    }),
    getWorker: build.query<Worker, number>({
      query: (id) => `/workers/${id}`,
      providesTags: ['Worker'],
    }),
    createWorker: build.mutation<CreateWorkerResponse, WorkerRequest>({
      query: (body) => ({ url: '/workers', method: 'POST', body }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
    updateWorker: build.mutation<void, { id: number; body: WorkerRequest }>({
      query: ({ id, body }) => ({ url: `/workers/${id}`, method: 'PUT', body }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
    countByStatus: build.query<CountResponse, string>({
      query: (status) => ({ url: '/workers/count_by_status', params: { status } }),
      providesTags: ['Worker'],
    }),
    countByStatusGreaterThan: build.query<CountResponse, string>({
      query: (status) => ({ url: '/workers/count_by_status_greater_than', params: { status } }),
      providesTags: ['Worker'],
    }),
    ratingLessThan: build.query<Worker[], number>({
      query: (rating) => ({ url: '/workers/rating_less_than', params: { rating } }),
      providesTags: ['Worker'],
    }),
    hireWorker: build.mutation<void, { id: number; organization_id: number }>({
      query: ({ id, organization_id }) => ({ url: `/workers/${id}/hire`, method: 'POST', body: { organization_id } }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
    indexSalaries: build.mutation<CountResponse, { id: number; coefficient: number }>({
      query: ({ id, coefficient }) => ({
        url: `/organizations/${id}/index_salaries`,
        method: 'POST',
        body: { coefficient },
      }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
    deleteWorker: build.mutation<void, number>({
      query: (id) => ({ url: `/workers/${id}`, method: 'DELETE' }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),

    listCoordinates: build.query<Page<Coordinates>, ListParams>({
      query: (params) => ({ url: '/coordinates', params }),
      providesTags: ['Coordinates'],
    }),
    createCoordinates: build.mutation<IdResponse, { x: number; y: number }>({
      query: (body) => ({ url: '/coordinates', method: 'POST', body }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
    updateCoordinates: build.mutation<void, { id: number; body: { x: number; y: number } }>({
      query: ({ id, body }) => ({ url: `/coordinates/${id}`, method: 'PUT', body }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
    deleteCoordinates: build.mutation<void, number>({
      query: (id) => ({ url: `/coordinates/${id}`, method: 'DELETE' }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),

    listLocations: build.query<Page<Location>, ListParams>({
      query: (params) => ({ url: '/locations', params }),
      providesTags: ['Location'],
    }),
    createLocation: build.mutation<IdResponse, LocationFields>({
      query: (body) => ({ url: '/locations', method: 'POST', body }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
    updateLocation: build.mutation<void, { id: number; body: LocationFields }>({
      query: ({ id, body }) => ({ url: `/locations/${id}`, method: 'PUT', body }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
    deleteLocation: build.mutation<void, number>({
      query: (id) => ({ url: `/locations/${id}`, method: 'DELETE' }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),

    listAddresses: build.query<Page<Address>, ListParams & { street?: string }>({
      query: (params) => ({ url: '/addresses', params }),
      providesTags: ['Address'],
    }),
    createAddress: build.mutation<IdResponse, AddressRequest>({
      query: (body) => ({ url: '/addresses', method: 'POST', body }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
    updateAddress: build.mutation<void, { id: number; body: AddressRequest }>({
      query: ({ id, body }) => ({ url: `/addresses/${id}`, method: 'PUT', body }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
    deleteAddress: build.mutation<void, number>({
      query: (id) => ({ url: `/addresses/${id}`, method: 'DELETE' }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),

    listPersons: build.query<Page<Person>, PersonListParams>({
      query: (params) => ({ url: '/persons', params }),
      providesTags: ['Person'],
    }),
    createPerson: build.mutation<IdResponse, PersonWriteRequest>({
      query: (body) => ({ url: '/persons', method: 'POST', body }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
    updatePerson: build.mutation<void, { id: number; body: PersonWriteRequest }>({
      query: ({ id, body }) => ({ url: `/persons/${id}`, method: 'PUT', body }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
    deletePerson: build.mutation<void, number>({
      query: (id) => ({ url: `/persons/${id}`, method: 'DELETE' }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),

    listOrganizations: build.query<Page<Organization>, OrganizationListParams>({
      query: (params) => ({ url: '/organizations', params }),
      providesTags: ['Organization'],
    }),
    createOrganization: build.mutation<IdResponse, OrganizationRequest>({
      query: (body) => ({ url: '/organizations', method: 'POST', body }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
    updateOrganization: build.mutation<void, { id: number; body: OrganizationRequest }>({
      query: ({ id, body }) => ({ url: `/organizations/${id}`, method: 'PUT', body }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
    deleteOrganization: build.mutation<void, number>({
      query: (id) => ({ url: `/organizations/${id}`, method: 'DELETE' }),
      invalidatesTags: (_result, error) => (error ? [] : [...dataTags]),
    }),
  }),
})

export const {
  useListImportsQuery,
  useImportWorkersMutation,
  useGetSessionQuery,
  useRegisterMutation,
  useLoginMutation,
  useLogoutMutation,
  useListWorkersQuery,
  useGetWorkerQuery,
  useCreateWorkerMutation,
  useUpdateWorkerMutation,
  useDeleteWorkerMutation,
  useLazyCountByStatusQuery,
  useLazyCountByStatusGreaterThanQuery,
  useLazyRatingLessThanQuery,
  useHireWorkerMutation,
  useIndexSalariesMutation,
  useListCoordinatesQuery,
  useCreateCoordinatesMutation,
  useUpdateCoordinatesMutation,
  useDeleteCoordinatesMutation,
  useListLocationsQuery,
  useCreateLocationMutation,
  useUpdateLocationMutation,
  useDeleteLocationMutation,
  useListAddressesQuery,
  useCreateAddressMutation,
  useUpdateAddressMutation,
  useDeleteAddressMutation,
  useListPersonsQuery,
  useCreatePersonMutation,
  useUpdatePersonMutation,
  useDeletePersonMutation,
  useListOrganizationsQuery,
  useCreateOrganizationMutation,
  useUpdateOrganizationMutation,
  useDeleteOrganizationMutation,
} = api
