import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Alert, App, Button, Card, Empty, Form, Input, Progress, Space, Spin, Table, Tag, Upload } from 'antd';
import { ArrowRightOutlined, CheckCircleOutlined, CloudUploadOutlined, DownloadOutlined,
  FileTextOutlined, LogoutOutlined, ReloadOutlined } from '@ant-design/icons';

const labels = {
  PENDING: ['Bekliyor', 'gold'], PROCESSING: ['İşleniyor', 'blue'], COMPLETED: ['Tamamlandı', 'green'],
  PARTIALLY_COMPLETED: ['Kısmi tamamlandı', 'orange'], FAILED: ['Başarısız', 'red']
};
const number = (value) => new Intl.NumberFormat('tr-TR').format(value ?? 0);
const date = (value) => value ? new Intl.DateTimeFormat('tr-TR', { day: '2-digit', month: 'short',
  hour: '2-digit', minute: '2-digit', timeZone: 'Europe/Istanbul' }).format(new Date(value)) : '—';
const active = (status) => status === 'PENDING' || status === 'PROCESSING';
function Status({ value }) { const [label, color] = labels[value] ?? [value, 'default']; return <Tag color={color}>{label}</Tag>; }

export default function Dashboard() {
  const { message } = App.useApp();
  const authorization = useRef('');
  const [connected, setConnected] = useState(false);
  const [user, setUser] = useState('');
  const [connecting, setConnecting] = useState(false);
  const [file, setFile] = useState(null);
  const [uploading, setUploading] = useState(false);
  const [downloading, setDownloading] = useState(false);
  const [jobs, setJobs] = useState([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(0);
  const [selectedId, setSelectedId] = useState(null);
  const [selected, setSelected] = useState(null);
  const [loadError, setLoadError] = useState('');
  const [form] = Form.useForm();

  const request = useCallback(async (path, options = {}) => {
    const response = await fetch(path, { ...options, headers: { Authorization: authorization.current, ...options.headers } });
    if (!response.ok) {
      const body = await response.json().catch(() => ({}));
      if (response.status === 401) { authorization.current = ''; setConnected(false); }
      throw new Error(response.status === 401 ? 'Kullanıcı adı veya parola doğrulanamadı.'
        : response.status === 503 ? 'İşlem kuyruğu dolu. Kısa süre sonra yeniden deneyin.'
        : body.message || `İstek tamamlanamadı (${response.status}).`);
    }
    return response;
  }, []);

  const refresh = useCallback(async () => {
    if (!connected) return;
    const token = authorization.current;
    try {
      const list = await (await request(`/api/v1/imports?page=${page}&size=20`)).json();
      if (authorization.current !== token) return;
      setJobs(list.content); setTotal(list.totalElements); setLoadError('');
      const id = selectedId || list.content[0]?.id;
      if (id) {
        setSelectedId(id);
        const found = list.content.find(job => job.id === id);
        const detail = found || await (await request(`/api/v1/imports/${id}`)).json();
        if (authorization.current === token) setSelected(detail);
      }
    } catch (error) { setLoadError(error.message); }
  }, [connected, page, selectedId, request]);

  useEffect(() => {
    refresh();
    if (!connected) return;
    const timer = setInterval(refresh, 2000);
    return () => clearInterval(timer);
  }, [refresh, connected]);

  async function login(values) {
    setConnecting(true);
    authorization.current = 'Basic ' + btoa(String.fromCharCode(...new TextEncoder().encode(values.username + ':' + values.password)));
    try {
      await request('/api/v1/imports?size=1');
      setUser(values.username); setConnected(true); setLoadError(''); form.resetFields(['password']);
    } catch (error) { message.error(error.message); }
    finally { setConnecting(false); }
  }

  function logout() {
    authorization.current = ''; setConnected(false); setJobs([]); setSelected(null); setSelectedId(null);
    setTotal(0); setPage(0); setFile(null); setLoadError('');
  }

  async function upload() {
    if (!file) return;
    setUploading(true);
    try {
      const body = new FormData(); body.append('file', file);
      const job = await (await request('/api/v1/imports', { method: 'POST', body,
        headers: { 'X-Requested-With': 'BulkBridge' } })).json();
      setSelectedId(job.id); setSelected(job); setPage(0); setFile(null);
      message.success('Dosyanız alındı. İşlemi aşağıdan takip edebilirsiniz.');
    } catch (error) { message.error(error.message); }
    finally { setUploading(false); }
  }

  async function download() {
    if (!selected) return;
    setDownloading(true);
    try {
      const response = await request(`/api/v1/imports/${selected.id}/errors/export`);
      const url = URL.createObjectURL(await response.blob());
      const link = document.createElement('a'); link.href = url; link.download = `errors-${selected.id}.csv`;
      document.body.appendChild(link); link.click(); link.remove();
      setTimeout(() => URL.revokeObjectURL(url), 30_000);
    } catch (error) { message.error(error.message); }
    finally { setDownloading(false); }
  }

  const columns = [
    { title: 'DOSYA', dataIndex: 'fileName', key: 'fileName', width: 260,
      render: (name, job) => <button className="file-link" onClick={() => { setSelectedId(job.id); setSelected(job); }}>
        <span className="file-icon"><FileTextOutlined /></span><span className="file-text"><strong>{name}</strong><small>{date(job.createdAt)}</small></span></button> },
    { title: 'DURUM', dataIndex: 'status', key: 'status', width: 165, render: value => <Status value={value} /> },
    { title: 'İŞLENEN', dataIndex: 'processedCount', key: 'processed', align: 'right', render: number },
    { title: 'BAŞARILI', dataIndex: 'successCount', key: 'success', align: 'right', render: value => <span className="success-text">{number(value)}</span> },
    { title: 'HATALI', dataIndex: 'errorCount', key: 'error', align: 'right', render: value => <span className={value ? 'error-text' : ''}>{number(value)}</span> },
    { title: 'MÜKERRER', dataIndex: 'duplicateCount', key: 'duplicate', align: 'right', render: number },
    { title: '', key: 'select', width: 72, render: (_, job) => <Button type="text" aria-label={`${job.fileName} detayını göster`}
      icon={<ArrowRightOutlined />} onClick={() => { setSelectedId(job.id); setSelected(job); }} /> }
  ];

  return <div className="shell">
    <header className="topbar"><div className="brand"><span className="brand-mark"><i/><i/><i/></span>BulkBridge<span className="brand-label">VERİ AKTARIMI</span></div>
      {connected ? <Space size={16}><span className="connection"><i/> Canlı takip</span><span className="username">{user}</span>
        <Button type="text" icon={<LogoutOutlined />} onClick={logout}>Çıkış</Button></Space> : <span className="topbar-note">Dosyadan sonuca, kontrollü aktarım.</span>}
    </header>
    <main>
      <div className="page-heading"><div><p className="eyebrow">ÇALIŞMA ALANI</p><h1>Veri aktarım merkezi</h1>
        <p className="intro">CSV dosyalarınızı yükleyin, ilerlemeyi izleyin ve sonuçları inceleyin.</p></div>
        <div className="capacity-note"><CheckCircleOutlined/><span>Tek dosyada<strong>1 milyon kayda kadar</strong></span></div>
      </div>

      {!connected && <Card className="login-card"><div className="login-description"><h2>Çalışma alanına bağlanın</h2><p>Kullanıcı adı ve parolanızla işlemlerinize erişin.</p></div>
        <Form form={form} layout="vertical" onFinish={login} initialValues={{ username: 'admin' }} className="login-form">
          <Form.Item name="username" label="Kullanıcı adı" rules={[{ required: true, message: 'Kullanıcı adını girin.' }]}><Input autoComplete="username" /></Form.Item>
          <Form.Item name="password" label="Parola" rules={[{ required: true, message: 'Parolanızı girin.' }]}><Input.Password autoComplete="current-password" /></Form.Item>
          <Button htmlType="submit" type="primary" loading={connecting}>Bağlan <ArrowRightOutlined/></Button>
        </Form>
      </Card>}

      {loadError && <Alert type="error" showIcon message="İşlemler yenilenemedi" description={loadError} className="load-error" />}

      <div className="workspace-grid">
        <Card className="upload-card" title={<span>Yeni aktarım <span className="section-number">01</span></span>}>
          <p className="section-copy">Müşteri kayıtlarını içeren CSV dosyanızı seçin.</p>
          <Upload.Dragger disabled={!connected || uploading} accept=".csv,text/csv" maxCount={1}
            fileList={file ? [{ uid: file.uid, name: file.name }] : []} onRemove={() => setFile(null)}
            beforeUpload={candidate => {
              if (candidate.size > 250 * 1024 * 1024) { message.error('Dosya boyutu 250 MiB sınırını aşıyor.'); return Upload.LIST_IGNORE; }
              if (!candidate.name.toLowerCase().endsWith('.csv')) { message.error('Bir CSV dosyası seçin.'); return Upload.LIST_IGNORE; }
              setFile(candidate); return false;
            }}>
            <div className="upload-symbol"><CloudUploadOutlined/></div>
            <p className="upload-title">Dosyanızı buraya bırakın</p><p className="upload-description">veya seçmek için tıklayın</p>
            <span className="upload-limit">CSV · UTF-8 · En fazla 250 MiB</span>
          </Upload.Dragger>
          <Button type="primary" block size="large" loading={uploading} disabled={!connected || !file} onClick={upload} icon={<ArrowRightOutlined/>}>Aktarımı başlat</Button>
          <p className="upload-footnote">Geçersiz ve mükerrer kayıtlar ayrı raporlanır.</p>
        </Card>

        <Card className="progress-card" title={<span>İşlem özeti <span className="section-number">02</span></span>}
          extra={selected && <Status value={selected.status} />}>
          {selected ? <>
            <div className="selected-file"><span className="file-icon large"><FileTextOutlined/></span><div><h2>{selected.fileName}</h2>
              <p>{date(selected.createdAt)} · {(selected.fileSize / 1024 / 1024).toFixed(2)} MiB</p></div></div>
            <div className="progress-caption"><span>{active(selected.status) && <Spin size="small"/>} {number(selected.processedCount)} kayıt işlendi</span>
              <strong>{selected.progressPercent == null ? (active(selected.status) ? 'İşlem sürüyor' : 'İşlem durdu') : `%${Math.round(selected.progressPercent)}`}</strong></div>
            <Progress percent={selected.progressPercent ?? 0} showInfo={false} status={selected.status === 'FAILED' ? 'exception' : active(selected.status) ? 'active' : 'normal'} strokeColor="#167a6f" />
            <p className="progress-note">{selected.totalCount == null ? (active(selected.status)
              ? 'Toplam kayıt sayısı, dosya okuması tamamlandığında kesinleşir.'
              : 'Dosya tamamlanamadı; sayaçlar kaydedilen kayıtları gösterir.')
              : `${number(selected.totalCount)} kayıt değerlendirildi${selected.durationSeconds != null ? ` · ${selected.durationSeconds.toFixed(2)} saniye` : ''}.`}</p>
            <div className="count-grid">
              <div><span><i className="dot green"/>Başarılı</span><strong className="success-text">{number(selected.successCount)}</strong></div>
              <div><span><i className="dot red"/>Hatalı</span><strong>{number(selected.errorCount)}</strong></div>
              <div><span><i className="dot amber"/>Mükerrer</span><strong>{number(selected.duplicateCount)}</strong></div>
            </div>
            {selected.failureReason && <Alert type="error" showIcon description={selected.failureReason} />}
            <div className="report-row"><p>Hatalı ve mükerrer kayıtları inceleyin.</p><Button icon={<DownloadOutlined/>} onClick={download} loading={downloading} disabled={active(selected.status)}>Hata raporu</Button></div>
          </> : <div className="summary-empty"><div className="empty-chart"><span/><span/><span/><span/></div><h3>İşlem sonuçları burada görünecek</h3>
            <p>Yeni bir dosya yükleyin veya geçmişten bir işlem seçin.</p></div>}
        </Card>
      </div>

      <Card className="history-card" title={<span>Aktarım geçmişi <span className="history-count">{number(total)}</span></span>}
        extra={<Button type="text" icon={<ReloadOutlined/>} onClick={refresh} disabled={!connected}>Yenile</Button>}>
        <Table rowKey="id" columns={columns} dataSource={jobs} scroll={{ x: 900 }}
          rowClassName={job => job.id === selectedId ? 'selected-row' : ''}
          pagination={{ current: page + 1, pageSize: 20, total, showSizeChanger: false,
            onChange: value => setPage(value - 1), showTotal: count => `${number(count)} işlem` }}
          locale={{ emptyText: <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={connected ? 'Henüz dosya yüklenmedi.' : 'Aktarım geçmişini görmek için bağlanın.'} /> }} />
      </Card>
      <footer><span>BulkBridge</span><span>Her kayıt sayılır. Her sonuç izlenebilir.</span></footer>
    </main>
  </div>;
}
