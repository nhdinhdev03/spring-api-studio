package io.github.nhdinhdev03.apistudio.test.slice;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "slice_books")
public class TestBook {

    @Id
    private Long id;
    private String title;

    protected TestBook() {
    }

    public TestBook(Long id, String title) {
        this.id = id;
        this.title = title;
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }
}
