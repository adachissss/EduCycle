import { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Card, Col, Input, InputNumber, Row, Select, Space, Typography } from 'antd';
import { SearchOutlined } from '@ant-design/icons';
import { useNavigate, useSearchParams } from 'react-router-dom';
import type { ItemListParams } from '@educycle/api';
import { listCategories, listItems } from '@educycle/api';
import { EmptyState, ErrorState, ItemCard, LoadingBlock, PageHeader, yuanToCents } from '@educycle/shared';

const PAGE_SIZE = 12;

/**
 * 商品列表（04 §3.1）：关键字/品类/模式/价格筛选 + 卡片网格 + 加载更多。
 * 品类入口携带 categoryId 进入（来自首页）。
 */
export function ItemsPage() {
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();

  // 筛选状态（keyword 提交后才进 queryKey）
  const [keywordInput, setKeywordInput] = useState('');
  const [keyword, setKeyword] = useState('');
  const [categoryId, setCategoryId] = useState<string | undefined>(searchParams.get('categoryId') ?? undefined);
  const [mode, setMode] = useState<'sale' | 'rent' | undefined>(undefined);
  // 默认可交易（AVAILABLE）；可切 已预约/租出中/全部（租赁约定确认后商品锁定为已预约）
  const [availability, setAvailability] = useState<NonNullable<ItemListParams['availability']>>('available');
  const [priceMin, setPriceMin] = useState<number | undefined>(undefined);
  const [priceMax, setPriceMax] = useState<number | undefined>(undefined);
  const [page, setPage] = useState(0);

  // 首页入口 → 品类筛选 / 关键字搜索
  useEffect(() => {
    const c = searchParams.get('categoryId');
    const k = searchParams.get('keyword');
    if (c || k) {
      if (c) setCategoryId(c);
      if (k) {
        setKeyword(k);
        setKeywordInput(k);
      }
      setSearchParams({}, { replace: true });
    }
  }, [searchParams, setSearchParams]);

  const categories = useQuery({ queryKey: ['categories'], queryFn: listCategories });

  // 累积式加载：page 恒 0，size 递增，避免前端拼页
  const params: ItemListParams = useMemo(
    () => ({
      keyword: keyword || undefined,
      categoryId,
      mode,
      availability,
      priceMin: mode && priceMin != null ? yuanToCents(priceMin) : undefined,
      priceMax: mode && priceMax != null ? yuanToCents(priceMax) : undefined,
      page: 0,
      size: (page + 1) * PAGE_SIZE,
    }),
    [keyword, categoryId, mode, availability, priceMin, priceMax, page],
  );

  const itemsQ = useQuery({ queryKey: ['items', params], queryFn: () => listItems(params) });

  const hasFilter = Boolean(keyword || categoryId || mode || priceMin != null || priceMax != null);
  const clearFilters = () => {
    setKeyword('');
    setKeywordInput('');
    setCategoryId(undefined);
    setMode(undefined);
    setPriceMin(undefined);
    setPriceMax(undefined);
    setPage(0);
  };

  const total = itemsQ.data?.total ?? 0;
  const shown = itemsQ.data?.items.length ?? 0;

  return (
    <div style={{ maxWidth: 1080, margin: '0 auto' }}>
      <PageHeader title="商品市场" />

      {/* 筛选栏 */}
      <Card size="small" style={{ marginBottom: 16 }}>
        <Space wrap size={[12, 12]}>
          <Input
            allowClear
            placeholder="搜索商品"
            prefix={<SearchOutlined />}
            style={{ width: 200 }}
            value={keywordInput}
            onChange={(e) => setKeywordInput(e.target.value)}
            onPressEnter={() => {
              setKeyword(keywordInput.trim());
              setPage(0);
            }}
          />
          <Button
            type="primary"
            onClick={() => {
              setKeyword(keywordInput.trim());
              setPage(0);
            }}
          >
            查询
          </Button>
          <Select
            allowClear
            placeholder="品类"
            style={{ width: 150 }}
            value={categoryId}
            onChange={(v) => {
              setCategoryId(v);
              setPage(0);
            }}
            options={categories.data?.map((c) => ({ label: c.name, value: c.id }))}
          />
          <Select
            allowClear
            placeholder="交易方式"
            style={{ width: 120 }}
            value={mode}
            onChange={(v) => {
              setMode(v);
              setPage(0);
            }}
            options={[
              { label: '出售', value: 'sale' },
              { label: '出租', value: 'rent' },
            ]}
          />
          <Select
            placeholder="状态"
            style={{ width: 120 }}
            value={availability}
            onChange={(v) => {
              setAvailability(v);
              setPage(0);
            }}
            options={[
              { label: '可交易', value: 'available' },
              { label: '已预约', value: 'occupied' },
              { label: '租出中', value: 'renting_out' },
              { label: '全部', value: 'all' },
            ]}
          />
          <Space size={4}>
            <InputNumber
              min={0}
              placeholder="最低价"
              style={{ width: 96 }}
              value={priceMin}
              onChange={(v) => setPriceMin(v ?? undefined)}
              disabled={!mode}
            />
            <span>-</span>
            <InputNumber
              min={0}
              placeholder="最高价"
              style={{ width: 96 }}
              value={priceMax}
              onChange={(v) => setPriceMax(v ?? undefined)}
              disabled={!mode}
            />
          </Space>
          {hasFilter && (
            <Button onClick={clearFilters}>清除筛选</Button>
          )}
        </Space>
      </Card>

      {itemsQ.isLoading ? (
        <LoadingBlock tip="商品加载中" />
      ) : itemsQ.isError ? (
        <ErrorState message={itemsQ.error.message} onRetry={() => void itemsQ.refetch()} />
      ) : total === 0 ? (
        <Card size="small">
          <EmptyState description="暂无符合条件的商品" />
          {hasFilter && (
            <div style={{ textAlign: 'center', marginTop: 8 }}>
              <Button onClick={clearFilters}>清除筛选</Button>
            </div>
          )}
        </Card>
      ) : (
        <>
          <Row gutter={[12, 12]}>
            {itemsQ.data?.items.map((it) => (
              <Col xs={24} sm={12} md={8} key={it.id}>
                <ItemCard item={it} onClick={() => navigate(`/items/${it.id}`)} />
              </Col>
            ))}
          </Row>
          <div style={{ textAlign: 'center', marginTop: 16 }}>
            {shown < total ? (
              <Button onClick={() => setPage((p) => p + 1)} loading={itemsQ.isFetching}>
                加载更多
              </Button>
            ) : (
              <Typography.Text type="secondary">没有更多了</Typography.Text>
            )}
          </div>
        </>
      )}
    </div>
  );
}
