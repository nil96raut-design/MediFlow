import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { apiClient, type ApiEnvelope } from './client';
import type {
  CreateMedicinePayload,
  MedicineItem,
  StorageType,
  UpdateMedicinePayload,
} from '../types/mediflow';

export interface MedicineSearchParams {
  q?: string;
  storageType?: StorageType | 'ALL';
  category?: string;
  activeOnly?: boolean;
}

export function useMedicines(params: MedicineSearchParams) {
  return useQuery({
    queryKey: ['medicines', params],
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<MedicineItem[]>>('/medicines', {
        params: {
          q: params.q || undefined,
          storageType: params.storageType && params.storageType !== 'ALL' ? params.storageType : undefined,
          category: params.category && params.category !== 'ALL' ? params.category : undefined,
          activeOnly: params.activeOnly ?? false,
        },
      });
      return res.data.data;
    },
  });
}

export function useCreateMedicine() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (payload: CreateMedicinePayload) => {
      const res = await apiClient.post<ApiEnvelope<MedicineItem>>('/medicines', payload);
      return res.data.data;
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['medicines'] });
    },
  });
}

export function useUpdateMedicine() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async ({ id, payload }: { id: number; payload: UpdateMedicinePayload }) => {
      const res = await apiClient.put<ApiEnvelope<MedicineItem>>(`/medicines/${id}`, payload);
      return res.data.data;
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['medicines'] });
      qc.invalidateQueries({ queryKey: ['inventory-batches'] });
      qc.invalidateQueries({ queryKey: ['inventory-summary'] });
    },
  });
}

export function useDeactivateMedicine() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (id: number) => {
      const res = await apiClient.delete<ApiEnvelope<MedicineItem>>(`/medicines/${id}`);
      return res.data.data;
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['medicines'] });
    },
  });
}
