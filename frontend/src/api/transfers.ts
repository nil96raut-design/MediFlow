import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { apiClient, type ApiEnvelope } from './client';
import type {
  CreateTransferPayload,
  LiveTransferItem,
  LiveTransferStatus,
  ReceiveTransferPayload,
  VerifyQrPayload,
} from '../types/mediflow';

function makeIdempotencyKey(): string {
  return typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : `idem-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

function invalidateTransferRelatedQueries(qc: ReturnType<typeof useQueryClient>) {
  qc.invalidateQueries({ queryKey: ['transfers'] });
  qc.invalidateQueries({ queryKey: ['transfer-track'] });
  qc.invalidateQueries({ queryKey: ['recommendations'] });
  qc.invalidateQueries({ queryKey: ['inventory-batches'] });
  qc.invalidateQueries({ queryKey: ['inventory-summary'] });
  qc.invalidateQueries({ queryKey: ['stock-movements'] });
  qc.invalidateQueries({ queryKey: ['dashboard-analytics'] });
  qc.invalidateQueries({ queryKey: ['reports-analytics'] });
  qc.invalidateQueries({ queryKey: ['hospital-overview'] });
  qc.invalidateQueries({ queryKey: ['alerts'] });
  qc.invalidateQueries({ queryKey: ['forecasts'] });
}

export function useTransfers(params: {
  status?: LiveTransferStatus | 'ALL';
  direction?: 'ALL' | 'INCOMING' | 'OUTGOING';
}) {
  return useQuery({
    queryKey: ['transfers', params],
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<LiveTransferItem[]>>('/transfers', {
        params: {
          status: params.status && params.status !== 'ALL' ? params.status : undefined,
          direction: params.direction && params.direction !== 'ALL' ? params.direction : undefined,
        },
      });
      return res.data.data;
    },
  });
}

export function useTrackTransfer(code?: string) {
  return useQuery({
    queryKey: ['transfer-track', code],
    enabled: Boolean(code && code.trim()),
    retry: false,
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<LiveTransferItem>>(
        `/transfers/track/${encodeURIComponent(code!.trim())}`
      );
      return res.data.data;
    },
  });
}

export function useCreateTransfer() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (payload: CreateTransferPayload) => {
      const res = await apiClient.post<ApiEnvelope<LiveTransferItem>>('/transfers', payload, {
        headers: { 'Idempotency-Key': makeIdempotencyKey() },
      });
      return res.data.data;
    },
    onSuccess: () => invalidateTransferRelatedQueries(qc),
  });
}

export function useApproveTransfer() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (id: number) => {
      const res = await apiClient.post<ApiEnvelope<LiveTransferItem>>(`/transfers/${id}/approve`);
      return res.data.data;
    },
    onSuccess: () => invalidateTransferRelatedQueries(qc),
  });
}

export function useRejectTransfer() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async ({ id, rejectionReason }: { id: number; rejectionReason: string }) => {
      const res = await apiClient.post<ApiEnvelope<LiveTransferItem>>(`/transfers/${id}/reject`, {
        rejectionReason,
      });
      return res.data.data;
    },
    onSuccess: () => invalidateTransferRelatedQueries(qc),
  });
}

export function useCancelTransfer() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async ({ id, reason }: { id: number; reason?: string }) => {
      const res = await apiClient.post<ApiEnvelope<LiveTransferItem>>(`/transfers/${id}/cancel`, {
        reason: reason || undefined,
      });
      return res.data.data;
    },
    onSuccess: () => invalidateTransferRelatedQueries(qc),
  });
}

export function useDispatchTransfer() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (input: number | { id: number; trackingCode?: string }) => {
      const id = typeof input === 'number' ? input : input.id;
      const trackingCode = typeof input === 'number' ? undefined : input.trackingCode;
      const res = await apiClient.post<ApiEnvelope<LiveTransferItem>>(
        `/transfers/${id}/dispatch`,
        trackingCode ? { trackingCode } : undefined,
        { headers: { 'Idempotency-Key': makeIdempotencyKey() } }
      );
      return res.data.data;
    },
    onSuccess: () => invalidateTransferRelatedQueries(qc),
  });
}

export function useDispatchByCode() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (code: string) => {
      const res = await apiClient.post<ApiEnvelope<LiveTransferItem>>(
        `/transfers/track/${encodeURIComponent(code.trim())}/dispatch`,
        null,
        { headers: { 'Idempotency-Key': makeIdempotencyKey() } }
      );
      return res.data.data;
    },
    onSuccess: () => invalidateTransferRelatedQueries(qc),
  });
}

export function useReceiveTransfer() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async ({ id, payload }: { id: number; payload: ReceiveTransferPayload }) => {
      const res = await apiClient.post<ApiEnvelope<LiveTransferItem>>(
        `/transfers/${id}/receive`,
        payload,
        { headers: { 'Idempotency-Key': makeIdempotencyKey() } }
      );
      return res.data.data;
    },
    onSuccess: () => invalidateTransferRelatedQueries(qc),
  });
}

export function useReceiveByCode() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async ({ code, payload }: { code: string; payload: ReceiveTransferPayload }) => {
      const res = await apiClient.post<ApiEnvelope<LiveTransferItem>>(
        `/transfers/track/${encodeURIComponent(code.trim())}/receive`,
        payload,
        { headers: { 'Idempotency-Key': makeIdempotencyKey() } }
      );
      return res.data.data;
    },
    onSuccess: () => invalidateTransferRelatedQueries(qc),
  });
}

export function useVerifyQrTransfer() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (payload: VerifyQrPayload) => {
      const res = await apiClient.post<ApiEnvelope<LiveTransferItem>>(
        '/transfers/verify-qr',
        payload,
        { headers: { 'Idempotency-Key': makeIdempotencyKey() } }
      );
      return res.data.data;
    },
    onSuccess: () => invalidateTransferRelatedQueries(qc),
  });
}
