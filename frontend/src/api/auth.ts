import { useQuery } from '@tanstack/react-query';
import { apiClient, type ApiEnvelope } from './client';
import type { DemoUser, HospitalOverviewItem, HospitalSummaryItem } from '../types/mediflow';

export interface LoginResponsePayload {
  accessToken: string;
  tokenType: string;
  expiresInSeconds: number;
  user: DemoUser;
}

export async function loginApi(email: string, password: string): Promise<LoginResponsePayload> {
  const res = await apiClient.post<ApiEnvelope<LoginResponsePayload>>('/auth/login', {
    email,
    password,
  });
  return res.data.data;
}

export async function fetchMeApi(): Promise<DemoUser> {
  const res = await apiClient.get<ApiEnvelope<DemoUser>>('/auth/me');
  return res.data.data;
}

export function useScopedHospitals(enabled = true) {
  return useQuery({
    queryKey: ['scoped-hospitals'],
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<HospitalSummaryItem[]>>('/hospitals');
      return res.data.data;
    },
    enabled,
  });
}

export function useHospitalDirectory(enabled = true) {
  return useQuery({
    queryKey: ['hospital-directory'],
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<HospitalSummaryItem[]>>('/hospitals/directory');
      return res.data.data;
    },
    enabled,
  });
}

export function useHospitalOverview() {
  return useQuery({
    queryKey: ['hospital-overview'],
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<HospitalOverviewItem[]>>('/hospitals/overview');
      return res.data.data;
    },
  });
}
