import { useEffect, useState } from 'react'
import CategoriesSection from '../components/home/CategoriesSection.jsx'
import FeaturedProducts from '../components/home/FeaturedProducts.jsx'
import Hero from '../components/home/Hero.jsx'
import OwnerCallToAction from '../components/home/OwnerCallToAction.jsx'
import Partners from '../components/home/Partners.jsx'
import WhyChooseUs from '../components/home/WhyChooseUs.jsx'
import Footer from '../components/layout/Footer.jsx'
import Header from '../components/layout/Header.jsx'
import { getCatalogProducts } from '../services/productApi.js'

const HOME_PAGE_SIZE = 8

export default function HomePage() {
  const [searchValue, setSearchValue] = useState('')
  const [activeFilter, setActiveFilter] = useState('best-selling')
  const [page, setPage] = useState(1)
  const [products, setProducts] = useState([])
  const [hasNextPage, setHasNextPage] = useState(false)
  const [isLoading, setIsLoading] = useState(true)
  const [loadError, setLoadError] = useState('')
  const [retryToken, setRetryToken] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    const timer = window.setTimeout(async () => {
      setProducts([])
      setHasNextPage(false)
      setIsLoading(true)
      setLoadError('')
      try {
        const result = await getCatalogProducts({
          search: searchValue.trim(),
          sort: activeFilter,
          limit: HOME_PAGE_SIZE + 1,
          offset: (page - 1) * HOME_PAGE_SIZE,
          signal: controller.signal,
        })
        setProducts(result.slice(0, HOME_PAGE_SIZE))
        setHasNextPage(result.length > HOME_PAGE_SIZE)
      } catch (error) {
        if (error.name !== 'AbortError') setLoadError(error.message)
      } finally {
        if (!controller.signal.aborted) setIsLoading(false)
      }
    }, 250)

    return () => {
      window.clearTimeout(timer)
      controller.abort()
    }
  }, [activeFilter, page, retryToken, searchValue])

  const changeSearch = (value) => {
    setSearchValue(value)
    setPage(1)
  }

  const changeSort = (value) => {
    setActiveFilter(value)
    setPage(1)
  }

  const scrollToProducts = () => document.getElementById('products')?.scrollIntoView({ behavior: 'smooth' })

  return (
    <div id="top" className="flex min-h-screen flex-col bg-white font-sans text-[#111827]">
      <Header searchValue={searchValue} onSearchChange={changeSearch} onSearch={scrollToProducts} />
      <main className="flex-1">
        <Hero searchValue={searchValue} onSearchChange={changeSearch} onSearch={scrollToProducts} />
        <CategoriesSection />
        <FeaturedProducts
          products={products}
          activeFilter={activeFilter}
          onSelectFilter={changeSort}
          currentPage={page}
          hasPreviousPage={page > 1}
          hasNextPage={hasNextPage}
          onPageChange={setPage}
          searchValue={searchValue}
          isLoading={isLoading}
          loadError={loadError}
          onRetry={() => setRetryToken((value) => value + 1)}
        />
        <WhyChooseUs />
        <OwnerCallToAction />
        <Partners />
      </main>
      <Footer />
    </div>
  )
}
