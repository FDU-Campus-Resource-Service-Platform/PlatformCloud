package com.oriole.platform.common.api;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class PageR<T> implements Serializable {

    private List<T> list = new ArrayList<>();
    private long total;
    private int page;
    private int size;
    private int totalPage;

    public PageR() {
    }

    public PageR(long total, int page, int size) {
        this.total = total;
        this.page = page;
        this.size = size;
        this.totalPage = size == 0 ? 0 : (int) Math.ceil((double) total / size);
    }

    public void addAll(Collection<? extends T> values) {
        if (values != null) {
            list.addAll(values);
        }
    }

    public void add(T value) {
        if (value != null) {
            list.add(value);
        }
    }

    public List<T> getList() { return list; }
    public void setList(List<T> list) { this.list = list; }
    public long getTotal() { return total; }
    public void setTotal(long total) { this.total = total; }
    public int getPage() { return page; }
    public void setPage(int page) { this.page = page; }
    public int getSize() { return size; }
    public void setSize(int size) { this.size = size; }
    public int getTotalPage() { return totalPage; }
    public void setTotalPage(int totalPage) { this.totalPage = totalPage; }
}
