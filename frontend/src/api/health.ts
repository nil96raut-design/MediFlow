import { useQuery } from '@tanstack/react-query';
import { apiClient } from './client';

export interface BackendHealthPayload {
  service: string;
  version: string;
  status: string;
  database: string;
  profiles: string[];
}

interface ApiEnvelope<T> {
  data: T;
  requestId: string;
  timestamp: string;
}

export function useBackendHealth() {
  return useQuery({
    queryKey: ['backend-health'],
    queryFn: async () => {
      const response = await apiClient.get<ApiEnvelope<BackendHealthPayload>>('/health');
      return response.data.data;
    },
    retry: 1,
    refetchInterval: 30_000,
  });
}
