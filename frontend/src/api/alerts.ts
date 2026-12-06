import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { apiClient, type ApiEnvelope } from './client';
import type {
  AlertEvaluationSummary,
  AlertItem,
  AlertSeverity,
  AlertStatus,
  AlertType,
} from '../types/mediflow';

export interface AlertFilterParams {
  hospitalId?: number;
  status?: AlertStatus | 'ALL';
  severity?: AlertSeverity | 'ALL';
  alertType?: AlertType | 'ALL';
}

export function useAlerts(params: AlertFilterParams) {
  return useQuery({
    queryKey: ['alerts', params],
    queryFn: async () => {
      const res = await apiClient.get<ApiEnvelope<AlertItem[]>>('/alerts', {
        params: {
          hospitalId: params.hospitalId || undefined,
          status: params.status && params.status !== 'ALL' ? params.status : undefined,
          severity: params.severity && params.severity !== 'ALL' ? params.severity : undefined,
          alertType: params.alertType && params.alertType !== 'ALL' ? params.alertType : undefined,
        },
      });
      return res.data.data;
    },
  });
}

export function useAcknowledgeAlert() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (alertId: number) => {
      const res = await apiClient.post<ApiEnvelope<AlertItem>>(`/alerts/${alertId}/acknowledge`);
      return res.data.data;
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['alerts'] });
      qc.invalidateQueries({ queryKey: ['dashboard-analytics'] });
    },
  });
}

export function useEvaluateAlerts() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async () => {
      const res = await apiClient.post<ApiEnvelope<AlertEvaluationSummary>>('/alerts/evaluate');
      return res.data.data;
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['alerts'] });
      qc.invalidateQueries({ queryKey: ['dashboard-analytics'] });
    },
  });
}
