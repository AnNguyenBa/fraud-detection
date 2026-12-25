export function formatNumber(value: number | null | undefined, digits = 2): string {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return '—';
  }
  return new Intl.NumberFormat('vi-VN', {
    minimumFractionDigits: digits,
    maximumFractionDigits: digits
  }).format(value);
}

export function formatInteger(value: number | null | undefined): string {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return '—';
  }
  return new Intl.NumberFormat('vi-VN').format(value);
}

export function formatPercent(ratio: number | null | undefined, digits = 2): string {
  if (ratio === null || ratio === undefined || !Number.isFinite(ratio)) {
    return '—';
  }
  return `${formatNumber(ratio * 100, digits)}%`;
}

export function formatDateTime(value: string | null | undefined): string {
  if (!value) {
    return '—';
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return value;
  }
  return new Intl.DateTimeFormat('vi-VN', {
    dateStyle: 'short',
    timeStyle: 'medium'
  }).format(date);
}

export function riskLabel(riskLevel: string | null | undefined): string {
  switch (riskLevel) {
    case 'CAO':
      return 'Rủi ro cao';
    case 'TRUNG_BINH':
      return 'Cần lưu ý';
    case 'THAP':
      return 'An toàn';
    default:
      return 'Chưa đánh giá';
  }
}

export function riskBadgeClass(riskLevel: string | null | undefined): string {
  switch (riskLevel) {
    case 'CAO':
      return 'badge-danger';
    case 'TRUNG_BINH':
      return 'badge-warning';
    case 'THAP':
      return 'badge-success';
    default:
      return 'badge-neutral';
  }
}

export function txnStatusLabel(status: string | null | undefined): string {
  switch (status) {
    case 'DA_CHAM':
      return 'Đã kiểm tra';
    case 'CHO_CHAM':
      return 'Chờ kiểm tra';
    case 'LOI_CHAM':
      return 'Lỗi xử lý';
    default:
      return status || '—';
  }
}

export function txnStatusBadgeClass(status: string | null | undefined): string {
  switch (status) {
    case 'DA_CHAM':
      return 'badge-success';
    case 'CHO_CHAM':
      return 'badge-info';
    case 'LOI_CHAM':
      return 'badge-danger';
    default:
      return 'badge-neutral';
  }
}

export function alertStatusLabel(status: string | null | undefined): string {
  switch (status) {
    case 'MOI':
      return 'Chưa xử lý';
    case 'DANG_XEM':
      return 'Đang xử lý';
    case 'DA_DONG':
      return 'Đã xử lý';
    default:
      return status || '—';
  }
}

export function alertStatusBadgeClass(status: string | null | undefined): string {
  switch (status) {
    case 'MOI':
      return 'badge-danger';
    case 'DANG_XEM':
      return 'badge-warning';
    case 'DA_DONG':
      return 'badge-success';
    default:
      return 'badge-neutral';
  }
}

export function verdictLabel(verdict: string | null | undefined): string {
  switch (verdict) {
    case 'GIAN_LAN':
      return 'Xác nhận gian lận';
    case 'BINH_THUONG':
      return 'Giao dịch bình thường';
    case 'CAN_XEM_THEM':
      return 'Cần xác minh thêm';
    default:
      return verdict || '—';
  }
}

export function predictionLabel(prediction: string | null | undefined): string {
  switch (prediction) {
    case 'FRAUD':
      return 'Nghi ngờ gian lận';
    case 'NORMAL':
      return 'Giao dịch bình thường';
    default:
      return 'Chưa có kết luận';
  }
}
