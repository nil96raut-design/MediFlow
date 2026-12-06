import axios from 'axios';

export const apiClient = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api/v1',
  timeout: 10000,
  headers: {
    'Content-Type': 'application/json',
  },
});

apiClient.interceptors.request.use((config) => {
  const token = localStorage.getItem('mediflow_access_token');
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

export interface ApiEnvelope<T> {
  data: T;
  requestId: string;
  timestamp: string;
}

export interface ApiErrorEnvelope {
  error?: {
    code?: string;
    message?: string;
    details?: Array<{ field: string; issue: string }>;
  };
}

export function extractApiErrorMessage(err: unknown): string {
  if (axios.isAxiosError<ApiErrorEnvelope>(err)) {
    const body = err.response?.data;
    if (body?.error?.details && body.error.details.length > 0) {
      return `${body.error.message ?? 'Validation error'}: ${body.error.details
        .map((d) => `${d.field} (${d.issue})`)
        .join(', ')}`;
    }
    if (body?.error?.message) {
      return body.error.message;
    }
    return err.message;
  }
  return err instanceof Error ? err.message : 'Unexpected error occurred.';
}
